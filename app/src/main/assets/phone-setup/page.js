import { gcm } from "./noble/aes.js";

const byId = (id) => document.getElementById(id);
const form = byId("setup");
const fields = byId("fields");
const status = byId("status");
const password = byId("password");
const mode = document.body.dataset.mode;
const path = location.pathname;
const token = /^\/s\/([A-Za-z0-9_-]{22})$/.exec(path)?.[1];
const encoder = new TextEncoder();
let key;
let phase = "opening";
let failure;
let notice;
let submitting = false;
let generation = 0;
let pollTimer;
let failedPolls = 0;
let finished = false;

function render() {
  const accepting = phase === "waiting" || phase === "failed";
  fields.disabled = submitting || !accepting;
  const message = status.getAttribute(`data-${notice ?? (phase === "failed" ? failure : phase)}`);
  if (message && status.textContent !== message) status.textContent = message;
}

function end(next) {
  phase = next;
  finished = true;
  notice = null;
  key?.fill(0);
  password.value = "";
  clearTimeout(pollTimer);
  render();
}

async function request(suffix, options) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 5000);
  try {
    const response = await fetch(`${path}/${suffix}`, {
      ...options,
      signal: controller.signal,
      cache: "no-store",
      credentials: "omit",
      redirect: "error",
    });
    return suffix === "status" && response.ok ? await response.json() : response.status;
  } finally {
    clearTimeout(timer);
  }
}

async function poll() {
  const started = generation;
  try {
    if (!submitting) {
      const current = await request("status");
      // An older poll can carry the only terminal reply; it takes precedence over the POST.
      if (current?.state === "already_saved") return end("already_saved");
      if (started !== generation) return;
      // The pairing also ends once the TV has saved, so a connected page keeps saying so.
      if (current === 404 || current === 410 || current?.state === "ended")
        return end(phase === "connected" ? "connected" : "ended");
      const { state, failure: category } = current;
      if (!["waiting", "testing", "confirm_on_tv", "failed", "connected"].includes(state)) {
        throw new Error("Unrecognized pairing status");
      }
      failedPolls = 0;
      const nextFailure = typeof category === "string" && status.hasAttribute(`data-${category}`) ? category : "other";
      if (state !== phase || (state === "failed" && nextFailure !== failure)) {
        notice = null;
        if (state !== "waiting") password.value = "";
      }
      phase = state;
      failure = nextFailure;
      render();
    }
  } catch {
    if (started === generation && ++failedPolls >= 3) end(phase === "connected" ? "connected" : "lost");
  } finally {
    if (!finished) pollTimer = setTimeout(poll, 1500);
  }
}

function seal() {
  const value = password.value;
  let values = [value];
  let limits = [1024];
  if (mode !== "PASSWORD") {
    const host = byId("host").value.trim();
    const port = byId("port").value.trim();
    const user = byId("username").value;
    const incomplete = (user.trim() === "") !== (value.trim() === "");
    if (!host || !/^[0-9]{1,5}$/.test(port) || +port < 1 || +port > 65535 ||
        (incomplete && !(mode === "EDIT" && value === ""))) return null;
    values = [host, port, user, value, byId("connection-name").value];
    limits = [255, 5, 256, 1024, 256];
  }
  const encoded = values.map((value) => encoder.encode(value));
  try {
    if (encoded.some((bytes, index) => bytes.length > limits[index])) return null;
    const plain = new Uint8Array(encoded.reduce((size, bytes) => size + 2 + bytes.length, 0));
    try {
      const view = new DataView(plain.buffer);
      let offset = 0;
      for (const bytes of encoded) {
        view.setUint16(offset, bytes.length);
        plain.set(bytes, offset + 2);
        offset += 2 + bytes.length;
      }
      const nonce = crypto.getRandomValues(new Uint8Array(12));
      const aad = encoder.encode(`tvh-phone-setup-v1:submit:${mode}:${token}`);
      const cipher = gcm(key, nonce, aad).encrypt(plain);
      const body = new Uint8Array(nonce.length + cipher.length);
      body.set(nonce);
      body.set(cipher, nonce.length);
      return body;
    } finally {
      plain.fill(0);
    }
  } finally {
    encoded.forEach((bytes) => bytes.fill(0));
  }
}

async function submit(event) {
  event.preventDefault();
  if (submitting || (phase !== "waiting" && phase !== "failed")) return;
  try {
    const body = seal();
    if (!body) {
      notice = "invalid";
      return;
    }
    password.value = "";
    generation++;
    submitting = true;
    notice = "testing";
    render();
    const reply = await request("submit", { method: "POST", body }).catch(() => null);
    if (phase === "already_saved") return;
    notice = null;
    // A lost acknowledgement does not tell us whether the TV accepted the submission.
    // Keep using the bounded status poll rather than submitting the credentials again.
    if (reply === 202 || reply === null) phase = "testing";
    else if (reply === 409) {
      phase = "testing";
      notice = "already_sent";
    }
    else if (reply === 400) notice = "invalid";
    else if (reply === 404 || reply === 410) end("ended");
    else end("lost");
  } catch {
    end("lost");
  } finally {
    submitting = false;
    render();
  }
}

function openPairing() {
  const fragment = location.hash.slice(1);
  if (!token || !/^[A-Za-z0-9_-]{43}$/.test(fragment) ||
      !["FIRST_RUN", "ADD", "EDIT", "PASSWORD"].includes(mode) || !globalThis.crypto?.getRandomValues) {
    return end("ended");
  }
  key = Uint8Array.from(atob(fragment.replace(/-/g, "+").replace(/_/g, "/")), (char) => char.charCodeAt(0));
  try {
    history.replaceState(null, "", path);
  } catch {
    return end("ended");
  }
  const picker = byId("servers");
  byId("address").hidden = mode === "PASSWORD";
  byId("saved-password").hidden = mode !== "EDIT" && mode !== "PASSWORD";
  byId("discovery").hidden = picker.options.length < 2;
  picker.addEventListener("change", () => {
    const choice = picker.selectedOptions[0];
    if (!choice?.value) return;
    byId("host").value = choice.dataset.host;
    byId("port").value = choice.dataset.port;
  });
  form.addEventListener("submit", submit);
  form.hidden = false;
  render();
  poll();
}

openPairing();
