module.exports = function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return res.status(405).json({ ok: false, error: "Method not allowed." });
  }

  const nvidia = Boolean((process.env.NVIDIA_API_KEY || "").trim());
  const gemini = Boolean((process.env.GEMINI_API_KEY || "").trim());
  const openRouter = Boolean((process.env.OPENROUTER_API_KEY || "").trim());
  const freeLlm = Boolean(
    (process.env.FREELLMAPI_BASE_URL || "").trim() &&
    (process.env.FREELLMAPI_API_KEY || "").trim()
  );
  const openAi = Boolean((process.env.OPENAI_API_KEY || "").trim());
  const firebase = Boolean((process.env.FIREBASE_WEB_API_KEY || "").trim());

  const selectedProvider = nvidia ? "nvidia" :
    gemini ? "gemini" :
    openRouter ? "openrouter" :
    freeLlm ? "freellmapi" :
    openAi ? "openai" : null;

  return res.status(200).json({
    ok: true,
    service: "AI Keyboard backend",
    firebaseConfigured: firebase,
    nvidiaConfigured: nvidia,
    geminiConfigured: gemini,
    providerConfigured: Boolean(selectedProvider),
    selectedProvider,
    nvidiaModel: nvidia
      ? (process.env.NVIDIA_MODEL || "nvidia/nemotron-3-ultra-550b-a55b").trim()
      : null
  });
};
