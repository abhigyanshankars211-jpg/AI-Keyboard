function send(res, status, payload) {
  res.status(status).setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Cache-Control", "no-store");
  return res.end(JSON.stringify(payload));
}

module.exports = async function handler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return send(res, 405, { error: "Method not allowed." });
  }

  const openAiKey = process.env.OPENAI_API_KEY;
  const firebaseApiKey = process.env.FIREBASE_WEB_API_KEY;
  if (!openAiKey || !firebaseApiKey) {
    return send(res, 503, { error: "AI service is not configured yet." });
  }

  const auth = req.headers.authorization || "";
  const accessToken = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!accessToken) return send(res, 401, { error: "Please sign in to use AI features." });

  try {
    // Validate the Firebase ID token with Firebase Authentication. Do not trust
    // client-supplied user IDs or decode an unsigned JWT locally.
    const identity = await fetch("https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=" + encodeURIComponent(firebaseApiKey), {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ idToken: accessToken })
    });
    if (!identity.ok) return send(res, 401, { error: "Your session has expired. Please sign in again." });
    const identityData = await identity.json();
    const user = identityData && Array.isArray(identityData.users) ? identityData.users[0] : null;
    if (!user || !user.localId) return send(res, 401, { error: "Invalid account session." });

    const { prompt, instruction, model } = req.body || {};
    if (typeof prompt !== "string" || !prompt.trim()) {
      return send(res, 400, { error: "Please enter some text first." });
    }
    if (prompt.length > 8000) {
      return send(res, 413, { error: "Text is too long. Please shorten it and try again." });
    }

    // Keep model selection server-controlled so the APK cannot force an expensive or
    // unavailable model. GPT-6.2 Sol is the recommended everyday-work default.
    const allowedModels = new Set(["gpt-6.2-sol", "gpt-6.2-astra", "gpt-6-luna"]);
    const configuredModel = process.env.OPENAI_MODEL || "gpt-6.2-sol";
    const selectedModel = allowedModels.has(configuredModel) ? configuredModel : "gpt-6.2-sol";
    const safeInstruction = typeof instruction === "string"
      ? instruction.slice(0, 1000)
      : "Answer helpfully and clearly.";

    const upstream = await fetch("https://api.openai.com/v1/responses", {
      method: "POST",
      headers: {
        "Authorization": "Bearer " + openAiKey,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        model: selectedModel,
        instructions: safeInstruction,
        input: prompt,
        max_output_tokens: 1000,
        store: false
      }),
      signal: AbortSignal.timeout(60000)
    });

    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      return send(res, upstream.status === 429 ? 429 : 502, {
        error: upstream.status === 429
          ? "AI usage limit reached. Please try again later."
          : "The AI service could not complete the request."
      });
    }

    const text = (data.output || [])
      .filter(item => item.type === "message" && item.role === "assistant")
      .flatMap(item => item.content || [])
      .filter(part => part.type === "output_text")
      .map(part => part.text || "")
      .join("\n")
      .trim();

    if (!text) return send(res, 502, { error: "The AI service returned no text." });
    return send(res, 200, { text });
  } catch {
    return send(res, 502, { error: "Could not reach the AI service. Please try again." });
  }
};
