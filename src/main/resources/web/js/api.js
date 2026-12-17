// The Sobek II JSON API. Every failure becomes an ApiError with a readable message.

export class ApiError extends Error {
  constructor(message, status = 0, problems = []) {
    super(message);
    this.status = status;
    this.problems = problems;
  }
}

async function call(path, options = {}) {
  let response;
  try {
    response = await fetch(path, { headers: { Accept: "application/json" }, ...options });
  } catch (error) {
    if (error.name === "AbortError") throw error;
    throw new ApiError("The Sobek II engine is not reachable. Is the server still running?");
  }
  let body = null;
  try {
    body = await response.json();
  } catch {
    // not JSON: handled below
  }
  if (!response.ok) {
    const message = body && body.error ? capitalise(body.error) : `The server answered ${response.status}.`;
    throw new ApiError(message, response.status, (body && body.problems) || []);
  }
  if (body === null) throw new ApiError("The server sent an answer that could not be read.", response.status);
  return body;
}

const json = (path, payload, signal) =>
  call(path, {
    method: "POST",
    headers: { Accept: "application/json", "Content-Type": "application/json" },
    body: JSON.stringify(payload),
    signal,
  });

const capitalise = (text) => (text ? text[0].toUpperCase() + text.slice(1) : text);

export const api = {
  info: () => call("/api/info"),
  library: () => call("/api/library"),
  defaults: () => call("/api/defaults"),
  validate: (config, signal) => json("/api/validate", { config }, signal),
  backtest: (request) => json("/api/backtest", request),
  importSettings: (text) =>
    call("/api/settings/import", { method: "POST", headers: { "Content-Type": "text/plain;charset=utf-8" }, body: text }),
};
