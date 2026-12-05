function send(res, status, payload) {
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Cache-Control", "no-store");
  return res.status(status).json(payload);
}

module.exports = async function handler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return send(res, 405, { error: "Method not allowed." });
  }

  const firebaseApiKey = (process.env.FIREBASE_WEB_API_KEY || "").trim();
  // Reuse the existing NVIDIA credential. It is separate from the text-AI provider.
  const nvidiaApiKey = (process.env.NVIDIA_API_KEY || "").trim();

  if (!firebaseApiKey) return send(res, 503, { error: "Image service authentication is not configured." });
  const auth = req.headers.authorization || "";
  const accessToken = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!accessToken) return send(res, 401, { error: "Please sign in to generate images." });

  try {
    const identity = await fetch(
      "https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=" + encodeURIComponent(firebaseApiKey),
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ idToken: accessToken }),
        signal: AbortSignal.timeout(15000)
      }
    );
    if (!identity.ok) return send(res, 401, { error: "Your session has expired. Please sign in again." });
    const identityData = await identity.json();
    if (!identityData?.users?.[0]?.localId) return send(res, 401, { error: "Invalid account session." });

    const { prompt } = req.body || {};
    if (typeof prompt !== "string" || !prompt.trim()) {
      return send(res, 400, { error: "Describe the image you want." });
    }
    if (prompt.length > 2000) {
      return send(res, 413, { error: "Image prompt is too long. Please shorten it." });
    }
    if (!nvidiaApiKey) {
      return send(res, 503, { error: "NVIDIA image generation is not configured. Existing text AI is unaffected." });
    }

    const upstream = await fetch(
      "https://ai.api.nvidia.com/v1/genai/black-forest-labs/flux.2-klein-4b",
      {
        method: "POST",
        headers: {
          "Authorization": "Bearer " + nvidiaApiKey,
          "Content-Type": "application/json",
          "Accept": "application/json"
        },
        body: JSON.stringify({
          mode: "Image Generation",
          prompt: prompt.trim(),
          height: 1024,
          width: 1024,
          cfg_scale: 0,
          image: null,
          samples: 1,
          seed: 0,
          steps: 4
        }),
        signal: AbortSignal.timeout(90000)
      }
    );

    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      // Preserve NVIDIA validation/auth/rate-limit details so the app can show
      // the real cause instead of a generic provider error.
      const detail = data?.detail;
      let message = data?.error?.message || data?.error || data?.message || "";
      if (!message && typeof detail === "string") message = detail;
      if (!message && Array.isArray(detail)) {
        message = detail.map((item) => {
          const loc = Array.isArray(item?.loc) ? item.loc.join(".") : "";
          const msg = typeof item?.msg === "string" ? item.msg : "";
          return [loc, msg].filter(Boolean).join(": ");
        }).filter(Boolean).join("; ");
      }
      if (!message) message = "NVIDIA image generation failed (HTTP " + upstream.status + ").";
      if (typeof message !== "string") message = JSON.stringify(message);
      return send(res, upstream.status >= 500 ? 502 : upstream.status, { error: message.slice(0, 500) });
    }

    // NVIDIA NIM returns image bytes as base64 in artifacts[0].base64.
    // Also accept OpenAI-compatible data[] responses for provider compatibility.
    const artifactBase64 = data?.artifacts?.[0]?.base64;
    const item = Array.isArray(data?.data) ? data.data[0] : null;
    const imageUrl = typeof item?.url === "string" ? item.url : "";
    const imageBase64 = typeof artifactBase64 === "string" && artifactBase64
      ? artifactBase64
      : (typeof item?.b64_json === "string" ? item.b64_json : "");

    if (!imageUrl && !imageBase64) {
      return send(res, 502, { error: "NVIDIA returned no image. Please try again." });
    }
    return send(res, 200, {
      imageUrl,
      imageBase64,
      model: "black-forest-labs/flux.2-klein-4b"
    });
  } catch (error) {
    return send(res, 502, {
      error: error?.name === "TimeoutError"
        ? "Image generation timed out. Try again."
        : "Could not connect to NVIDIA image generation service."
    });
  }
};
