const { createHmac, timingSafeEqual } = require("node:crypto");

const MAX_PROMPT_CHARS = 8000;
const ALLOWED_MODELS = new Set(["gpt-6.2-astra"]);

function send(res, status, payload) {
  res.status(status).setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Cache-Control", "no-store");
  return res.end(JSON.stringify(payload));
}

function verifySession(token, secret) {
  if (!token || !secret) return false;
  const parts = token.split(".");
  if (parts.length !== 3) return false;

  const [header, payload, signature] = parts;
  const expected = createHmac("sha256", secret)
    .update(header + "." + payload)
    .digest("base64url");

  const a = Buffer.from(signature);
  const b = Buffer.from(expected);
  if (a.length !== b.length || !timingSafeEqual(a, b)) return false;

  try {
    const claims = JSON.parse(Buffer.from(payload, "base64url").toString("utf8"));
    const now = Math.floor(Date.now() / 1000);
    return claims.iss === "ai-keyboard" &&
      typeof claims.sub === "string" &&
      claims.exp > now &&
      (!claims.nbf || claims.nbf <= now);
  } catch {
    return false;
  }
}

module.exports = async function handler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return send(res, 405, { error: "Method not allowed." });
  }

  const openAiKey = process.env.OPENAI_API_KEY;
  const sessionSecret = process.env.APP_SESSION_SECRET;
  if (!openAiKey || !sessionSecret) {
    return send(res, 503, { error: "AI service is not configured yet." });
  }

  const auth = req.headers.authorization || "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!verifySession(token, sessionSecret)) {
    return send(res, 401, { error: "Please sign in again to use AI features." });
  }

  const { prompt, instruction, model } = req.body || {};
  if (typeof prompt !== "string" || !prompt.trim()) {
    return send(res, 400, { error: "Please enter some text first." });
  }
  if (prompt.length > MAX_PROMPT_CHARS) {
    return send(res, 413, { error: "Text is too long. Please shorten it and try again." });
  }

  const selectedModel = typeof model === "string" && ALLOWED_MODELS.has(model)
    ? model
    : "gpt-6.2-astra";
  const safeInstruction = typeof instruction === "string"
    ? instruction.slice(0, 1000)
    : "Answer helpfully and clearly.";

  try {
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
      })
    });

    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      const status = upstream.status === 429 ? 429 : 502;
      return send(res, status, {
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
