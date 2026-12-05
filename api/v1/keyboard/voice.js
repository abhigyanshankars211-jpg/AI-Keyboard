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
  const nvidiaApiKey = (process.env.NVIDIA_API_KEY || "").trim();
  if (!firebaseApiKey) return send(res, 503, { error: "Voice service authentication is not configured." });

  const auth = req.headers.authorization || "";
  const accessToken = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!accessToken) return send(res, 401, { error: "Please sign in to generate voice." });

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

    const body = req.body || {};
    const text = typeof body.text === "string" ? body.text.trim() : "";
    const language = body.language === "en-US" ? "en-US" : "hi-IN";
    if (!text) return send(res, 400, { error: "Enter text to convert into speech." });
    if (text.length > 2000) return send(res, 413, { error: "Voice text is limited to 2,000 characters." });
    if (!nvidiaApiKey) return send(res, 503, { error: "NVIDIA voice is not configured. Use Android offline voice instead." });

    const form = new FormData();
    form.append("text", text);
    form.append("language", language);
    form.append("encoding", "LINEAR_PCM");
    form.append("sample_rate_hz", "22050");

    const upstream = await fetch(
      "https://877104f7-e885-42b9-8de8-f6e4c6303969.invocation.api.nvcf.nvidia.com/v1/audio/synthesize",
      {
        method: "POST",
        headers: { "Authorization": "Bearer " + nvidiaApiKey },
        body: form,
        signal: AbortSignal.timeout(90000)
      }
    );

    if (!upstream.ok) {
      const detail = await upstream.text().catch(() => "");
      return send(res, upstream.status >= 500 ? 502 : upstream.status, {
        error: ("NVIDIA voice generation failed (HTTP " + upstream.status + "). " + detail).slice(0, 450)
      });
    }
    const audio = Buffer.from(await upstream.arrayBuffer());
    if (audio.length < 44 || audio.length > 20 * 1024 * 1024) {
      return send(res, 502, { error: "NVIDIA returned invalid or oversized audio." });
    }
    return send(res, 200, {
      audioBase64: audio.toString("base64"),
      mimeType: "audio/wav",
      language,
      model: "magpie-tts-multilingual"
    });
  } catch (error) {
    return send(res, 502, {
      error: error?.name === "TimeoutError"
        ? "Voice generation timed out. Please try again."
        : "Could not connect to NVIDIA voice generation service."
    });
  }
};
