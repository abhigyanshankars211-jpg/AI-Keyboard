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
  const imageApiUrl = (process.env.IMAGE_GENERATION_API_URL || "").trim();
  const imageApiKey = (process.env.IMAGE_GENERATION_API_KEY || "").trim();
  const imageModel = (process.env.IMAGE_GENERATION_MODEL || "").trim();

  if (!firebaseApiKey) return send(res, 503, { error: "Image service authentication is not configured." });
  const auth = req.headers.authorization || "";
  const accessToken = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!accessToken) return send(res, 401, { error: "Please sign in to generate images." });

  try {
    const identity = await fetch(
      "https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=" + encodeURIComponent(firebaseApiKey),
      { method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ idToken: accessToken }), signal: AbortSignal.timeout(15000) }
    );
    if (!identity.ok) return send(res, 401, { error: "Your session has expired. Please sign in again." });
    const identityData = await identity.json();
    if (!identityData?.users?.[0]?.localId) return send(res, 401, { error: "Invalid account session." });

    const { prompt } = req.body || {};
    if (typeof prompt !== "string" || !prompt.trim()) return send(res, 400, { error: "Describe the image you want." });
    if (prompt.length > 2000) return send(res, 413, { error: "Image prompt is too long. Please shorten it." });

    if (!imageApiUrl || !imageApiKey || !imageModel) {
      return send(res, 503, { error: "Image generation is not configured yet. The existing text AI is unaffected." });
    }

    const upstream = await fetch(imageApiUrl, {
      method: "POST",
      headers: { "Authorization": "Bearer " + imageApiKey, "Content-Type": "application/json" },
      body: JSON.stringify({ model: imageModel, prompt: prompt.trim(), n: 1, size: "1024x1024" }),
      signal: AbortSignal.timeout(90000)
    });
    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      const detail = data?.error?.message || data?.error || "Image provider request failed.";
      return send(res, upstream.status >= 500 ? 502 : upstream.status, {
        error: (typeof detail === "string" ? detail : "Image provider returned an error.").slice(0, 300)
      });
    }
    const item = Array.isArray(data?.data) ? data.data[0] : null;
    const imageUrl = typeof item?.url === "string" ? item.url : "";
    const imageBase64 = typeof item?.b64_json === "string" ? item.b64_json : "";
    if (!imageUrl && !imageBase64) return send(res, 502, { error: "Image provider returned no image." });
    return send(res, 200, { imageUrl, imageBase64, model: data.model || imageModel });
  } catch (error) {
    return send(res, 502, { error: error?.name === "TimeoutError" ? "Image generation timed out. Try again." : "Could not connect to image generation service." });
  }
};
