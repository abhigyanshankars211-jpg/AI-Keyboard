function send(res, status, payload) {
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Cache-Control", "no-store");
  return res.status(status).json(payload);
}

function extractAssistantText(data) {
  const content = data?.choices?.[0]?.message?.content;
  if (typeof content === "string") return content.trim();
  if (Array.isArray(content)) {
    return content
      .filter(part => part && (part.type === "text" || part.type === "output_text"))
      .map(part => typeof part.text === "string" ? part.text : "")
      .join("\n")
      .trim();
  }
  return "";
}

module.exports = async function handler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return send(res, 405, { error: "Method not allowed." });
  }

  const freeLlmBaseUrl = (process.env.FREELLMAPI_BASE_URL || "").trim().replace(/\/+$/, "");
  const freeLlmApiKey = process.env.FREELLMAPI_API_KEY;
  const firebaseApiKey = process.env.FIREBASE_WEB_API_KEY;

  if (!freeLlmBaseUrl || !freeLlmApiKey || !firebaseApiKey) {
    return send(res, 503, {
      error: "AI service is not configured. Add FREELLMAPI_BASE_URL, FREELLMAPI_API_KEY and FIREBASE_WEB_API_KEY in Vercel."
    });
  }

  // FreeLLMAPI exposes an OpenAI-compatible API under /v1.
  const chatCompletionsUrl = freeLlmBaseUrl.endsWith("/v1")
    ? freeLlmBaseUrl + "/chat/completions"
    : freeLlmBaseUrl + "/v1/chat/completions";

  const auth = req.headers.authorization || "";
  const accessToken = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!accessToken) return send(res, 401, { error: "Please sign in to use AI features." });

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
    const user = identityData && Array.isArray(identityData.users) ? identityData.users[0] : null;
    if (!user || !user.localId) return send(res, 401, { error: "Invalid account session." });

    const { prompt, instruction } = req.body || {};
    if (typeof prompt !== "string" || !prompt.trim()) {
      return send(res, 400, { error: "Please enter some text first." });
    }
    if (prompt.length > 8000) {
      return send(res, 413, { error: "Text is too long. Please shorten it and try again." });
    }

    const safeInstruction = typeof instruction === "string" && instruction.trim()
      ? instruction.trim().slice(0, 1000)
      : "You are a helpful writing assistant. Follow the user's request and return only the useful result.";

    const model = (process.env.FREELLMAPI_MODEL || "auto").trim();
    const upstream = await fetch(chatCompletionsUrl, {
      method: "POST",
      headers: {
        "Authorization": "Bearer " + freeLlmApiKey,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        model,
        messages: [
          { role: "system", content: safeInstruction },
          { role: "user", content: prompt.trim() }
        ],
        max_tokens: 1200,
        stream: false
      }),
      signal: AbortSignal.timeout(45000)
    });

    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      const detail = data && data.error && typeof data.error.message === "string"
        ? data.error.message.slice(0, 400)
        : "The FreeLLMAPI service could not complete the request.";
      return send(res, upstream.status === 429 ? 429 : 502, { error: detail });
    }

    const outputText = extractAssistantText(data);
    if (!outputText) return send(res, 502, { error: "FreeLLMAPI returned no text." });

    return send(res, 200, {
      text: outputText,
      provider: "freellmapi",
      model: data.model || model
    });
  } catch (_) {
    return send(res, 502, { error: "Could not reach FreeLLMAPI. Please try again." });
  }
};
