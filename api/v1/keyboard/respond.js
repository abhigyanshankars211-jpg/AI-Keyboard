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
  const nvidiaApiKey = (process.env.NVIDIA_API_KEY || "").trim();
  const geminiApiKey = (process.env.GEMINI_API_KEY || "").trim();
  const openRouterApiKey = (process.env.OPENROUTER_API_KEY || "").trim();
  const freeLlmBaseUrl = (process.env.FREELLMAPI_BASE_URL || "").trim().replace(/\/+$/, "");
  const freeLlmApiKey = (process.env.FREELLMAPI_API_KEY || "").trim();
  const openAiApiKey = (process.env.OPENAI_API_KEY || "").trim();

  if (!firebaseApiKey) {
    return send(res, 503, { error: "AI service is not configured. Add FIREBASE_WEB_API_KEY in Vercel." });
  }

  // Try configured providers in order. Never call a paid provider unless explicitly configured.
  const providers = [];
  // Prefer NVIDIA Nemotron when configured; retain existing providers as automatic fallbacks.
  if (nvidiaApiKey) providers.push("nvidia");
  if (geminiApiKey) providers.push("gemini");
  if (openRouterApiKey) providers.push("openrouter");
  if (freeLlmBaseUrl && freeLlmApiKey) providers.push("freellmapi");
  // Paid OpenAI is excluded from fallback unless the owner explicitly opts in.
  if (openAiApiKey && process.env.ALLOW_PAID_OPENAI_FALLBACK === "true") {
    providers.push("openai");
  }

  if (providers.length === 0) {
    return send(res, 503, {
      error: "No AI provider is configured. Add a free provider key and endpoint in Vercel to enable fallback."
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
        signal: AbortSignal.timeout(providerTimeoutMs())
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

    const messages = [
      { role: "system", content: safeInstruction },
      { role: "user", content: prompt.trim() }
    ];
    const failures = [];
    // Bound the complete fallback chain inside the Vercel function execution window.
    // Each provider gets a fair share; retries cannot consume the entire request budget.
    const providerDeadline = Date.now() + 50000;
    const providerTimeoutMs = () => Math.max(
      1000,
      Math.min(30000, providerDeadline - Date.now() - 1000)
    );

    for (const provider of providers) {
      if (Date.now() >= providerDeadline) {
        failures.push("Remaining providers skipped because the AI request time budget was reached.");
        break;
      }
      try {
        let upstream;
        let model;

        if (provider === "nvidia") {
          model = (process.env.NVIDIA_MODEL || "nvidia/nemotron-3-ultra-550b-a55b").trim();
          upstream = await fetch("https://integrate.api.nvidia.com/v1/chat/completions", {
            method: "POST",
            headers: {
              "Authorization": "Bearer " + nvidiaApiKey,
              "Content-Type": "application/json",
              "Accept": "application/json"
            },
            body: JSON.stringify({
              model,
              messages,
              max_tokens: 1200,
              temperature: 0.7,
              top_p: 0.95,
              reasoning_effort: "none",
              stream: false
            }),
            signal: AbortSignal.timeout(providerTimeoutMs())
          });
        } else if (provider === "gemini") {
          const preferredModel = (process.env.GEMINI_MODEL || "gemini-3.5-flash-lite").trim();
          const geminiModels = [...new Set([preferredModel, "gemini-3.1-flash-lite"])];
          let geminiError = "";
          for (const candidateModel of geminiModels) {
            model = candidateModel;
            for (let attempt = 0; attempt < 2; attempt++) {
              upstream = await fetch(
                "https://generativelanguage.googleapis.com/v1beta/models/" + encodeURIComponent(model) + ":generateContent?key=" + encodeURIComponent(geminiApiKey),
                {
                  method: "POST",
                  headers: { "Content-Type": "application/json" },
                  body: JSON.stringify({
                    systemInstruction: { parts: [{ text: safeInstruction }] },
                    contents: [{ role: "user", parts: [{ text: prompt.trim() }] }],
                    generationConfig: { maxOutputTokens: 1200, temperature: 0.7 }
                  }),
                  signal: AbortSignal.timeout(providerTimeoutMs())
                }
              );
              if (upstream.ok) break;
              const errorData = await upstream.json().catch(() => ({}));
              geminiError = errorData?.error?.message || ("HTTP " + upstream.status);
              if (upstream.status === 503 && attempt === 0) {
                await new Promise(resolve => setTimeout(resolve, 900));
                continue;
              }
              break;
            }
            if (upstream.ok) break;
            if (upstream.status !== 404 && upstream.status !== 503) break;
          }
          if (!upstream?.ok) {
            failures.push("gemini (" + (model || preferredModel) + "): " + geminiError.slice(0, 180));
            continue;
          }
        } else if (provider === "openrouter") {
          model = (process.env.OPENROUTER_MODEL || "openrouter/free").trim();
          upstream = await fetch("https://openrouter.ai/api/v1/chat/completions", {
            method: "POST",
            headers: {
              "Authorization": "Bearer " + openRouterApiKey,
              "Content-Type": "application/json",
              "HTTP-Referer": "https://ai-keyboard-opal.vercel.app",
              "X-Title": "AI Keyboard"
            },
            body: JSON.stringify({ model, messages, max_tokens: 1200, stream: false }),
            signal: AbortSignal.timeout(providerTimeoutMs())
          });
        } else if (provider === "freellmapi") {
          const endpoint = freeLlmBaseUrl.endsWith("/v1")
            ? freeLlmBaseUrl + "/chat/completions"
            : freeLlmBaseUrl + "/v1/chat/completions";
          model = (process.env.FREELLMAPI_MODEL || "auto").trim();
          upstream = await fetch(endpoint, {
            method: "POST",
            headers: {
              "Authorization": "Bearer " + freeLlmApiKey,
              "Content-Type": "application/json"
            },
            body: JSON.stringify({ model, messages, max_tokens: 1200, stream: false }),
            signal: AbortSignal.timeout(providerTimeoutMs())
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
            signal: AbortSignal.timeout(providerTimeoutMs())
          });
        }

        const data = await upstream.json().catch(() => ({}));
        if (!upstream.ok) {
          const detail = data?.error?.message || data?.error || "Provider request failed.";
          const message = typeof detail === "string" ? detail : "Provider returned an error.";
          const safeReason = message.replace(/[\\r\\n]+/g, " ").slice(0, 180);
          failures.push(provider + ": " + safeReason);
          console.warn("[AI provider fallback]", {
            provider,
            model,
            status: upstream.status,
            reason: safeReason
          });
          // A quota/rate-limit or temporary provider failure moves to the next configured provider.
          if (upstream.status === 429 || upstream.status >= 500) continue;
          // Configuration/auth errors should not be hidden by trying unrelated providers.
          if (upstream.status === 401 || upstream.status === 403) continue;
          continue;
        }

        let outputText = "";
        if (provider === "gemini") {
          outputText = Array.isArray(data?.candidates?.[0]?.content?.parts)
            ? data.candidates[0].content.parts.map(part => typeof part.text === "string" ? part.text : "").join("\\n").trim()
            : "";
        } else if (provider === "openai") {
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

        if (outputText) {
          return send(res, 200, {
            text: outputText,
            provider,
            model: data.model || model,
            fallbackUsed: providers.indexOf(provider) > 0
          });
        }
        failures.push(provider + ": empty response");
      } catch (error) {
        const safeReason = error?.name === "TimeoutError" || error?.name === "AbortError"
          ? "request timed out"
          : "connection failed";
        failures.push(provider + ": " + safeReason);
        console.warn("[AI provider fallback]", { provider, model, reason: safeReason });
      }
    }

    const quotaHit = failures.some(item => /rate.?limit|quota|free-models-per-day|daily limit|resource_exhausted/i.test(item));
    return send(res, quotaHit ? 429 : 502, {
      error: "AI providers failed: " + failures.join(" | ").slice(0, 650)
    });
  } catch (_) {
    return send(res, 502, { error: "Could not reach the AI service. Please try again." });
  }
};
