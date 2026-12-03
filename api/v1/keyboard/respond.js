function send(res, status, payload) {
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Cache-Control", "no-store");
  return res.status(status).json(payload);
}

function extractAssistantText(data) {
  const choices = Array.isArray(data?.choices) ? data.choices : [];
  for (const choice of choices) {
    const message = choice?.message || choice?.delta || {};
    const content = message.content;
    if (typeof content === "string" && content.trim()) return content.trim();
    if (Array.isArray(content)) {
      const text = content
        .filter(part => part && ["text", "output_text"].includes(part.type))
        .map(part => typeof part.text === "string" ? part.text : "")
        .filter(Boolean)
        .join("\n")
        .trim();
      if (text) return text;
    }
    if (typeof message.refusal === "string" && message.refusal.trim()) return message.refusal.trim();
  }
  if (typeof data?.output_text === "string" && data.output_text.trim()) return data.output_text.trim();
  if (Array.isArray(data?.output)) {
    return data.output
      .flatMap(item => Array.isArray(item?.content) ? item.content : [])
      .filter(part => part?.type === "output_text" && typeof part.text === "string")
      .map(part => part.text)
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

  const firebaseApiKey = (process.env.FIREBASE_WEB_API_KEY || "").trim();
  const openRouterApiKey = (process.env.OPENROUTER_API_KEY || "").trim();
  const freeLlmBaseUrl = (process.env.FREELLMAPI_BASE_URL || "").trim().replace(/\/+$/, "");
  const freeLlmApiKey = (process.env.FREELLMAPI_API_KEY || "").trim();
  const openAiApiKey = (process.env.OPENAI_API_KEY || "").trim();

  if (!firebaseApiKey) {
    return send(res, 503, { error: "AI service is not configured. Add FIREBASE_WEB_API_KEY in Vercel." });
  }

  // Prefer the explicitly configured OpenRouter key, then the legacy providers.
  const provider = openRouterApiKey ? "openrouter"
    : (freeLlmBaseUrl && freeLlmApiKey) ? "freellmapi"
    : openAiApiKey ? "openai"
    : null;

  if (!provider) {
    return send(res, 503, {
      error: "AI service is not configured. Add OPENROUTER_API_KEY, or configure FreeLLMAPI/OpenAI in Vercel."
    });
  }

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

    let upstream;
    let model;

    if (provider === "openrouter") {
      model = (process.env.OPENROUTER_MODEL || "openrouter/free").trim();
      upstream = await fetch("https://openrouter.ai/api/v1/chat/completions", {
        method: "POST",
        headers: {
          "Authorization": "Bearer " + openRouterApiKey,
          "Content-Type": "application/json",
          "HTTP-Referer": "https://ai-keyboard-opal.vercel.app",
          "X-Title": "AI Keyboard"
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
    } else if (provider === "freellmapi") {
      const chatCompletionsUrl = freeLlmBaseUrl.endsWith("/v1")
        ? freeLlmBaseUrl + "/chat/completions"
        : freeLlmBaseUrl + "/v1/chat/completions";
      model = (process.env.FREELLMAPI_MODEL || "auto").trim();
      upstream = await fetch(chatCompletionsUrl, {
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
    } else {
      model = (process.env.OPENAI_MODEL || "gpt-4.1-mini").trim();
      upstream = await fetch("https://api.openai.com/v1/responses", {
        method: "POST",
        headers: {
          "Authorization": "Bearer " + openAiApiKey,
          "Content-Type": "application/json"
        },
        body: JSON.stringify({
          model,
          instructions: safeInstruction,
          input: prompt.trim(),
          max_output_tokens: 1200,
          store: false
        }),
        signal: AbortSignal.timeout(45000)
      });
    }

    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      const detail = data?.error?.message || data?.error || "The AI provider could not complete the request.";
      const message = typeof detail === "string" ? detail : "The AI provider returned an error.";
      return send(res, upstream.status === 429 ? 429 : 502, { error: message.slice(0, 400) });
    }

    let outputText = "";
    if (provider === "openai") {
      outputText = typeof data.output_text === "string" ? data.output_text.trim() : "";
      if (!outputText && Array.isArray(data.output)) {
        outputText = data.output
          .filter(item => item?.type === "message" && item.role === "assistant")
          .flatMap(item => Array.isArray(item.content) ? item.content : [])
          .filter(part => part?.type === "output_text")
          .map(part => typeof part.text === "string" ? part.text : "")
          .join("\n")
          .trim();
      }
    } else {
      outputText = extractAssistantText(data);
    }

    // Some free OpenRouter routes occasionally return an empty first completion.
    // Retry once before reporting a failure to the keyboard.
    if (!outputText && provider === "openrouter") {
      const retry = await fetch("https://openrouter.ai/api/v1/chat/completions", {
        method: "POST",
        headers: {
          "Authorization": "Bearer " + openRouterApiKey,
          "Content-Type": "application/json",
          "HTTP-Referer": "https://ai-keyboard-opal.vercel.app",
          "X-Title": "AI Keyboard"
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
        signal: AbortSignal.timeout(30000)
      });
      const retryData = await retry.json().catch(() => ({}));
      if (retry.ok) {
        const retryText = extractAssistantText(retryData);
        if (retryText) {
          return send(res, 200, { text: retryText, provider, model: retryData.model || model, retried: true });
        }
      }
    }

    if (!outputText) {
      const finishReason = data?.choices?.[0]?.finish_reason;
      return send(res, 502, {
        error: finishReason
          ? "The AI provider returned an empty answer (finish reason: " + String(finishReason).slice(0, 40) + "). Please try again."
          : "The AI provider returned an empty answer. Please try again."
      });
    }
    return send(res, 200, { text: outputText, provider, model: data.model || model });
  } catch (_) {
    return send(res, 502, { error: "Could not reach the AI service. Please try again." });
  }
};
