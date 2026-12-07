/**
 * KittyAddon cosmetics relay. Players running the mod connect here with a websocket, prove who they are, then share
 * their cosmetics with everyone else connected. Nothing is kept once a player disconnects.
 *
 * Proving who you are: Mojang gives every account a key pair (the one signed chat uses) and signs its public half
 * together with the account's uuid. The client signs this connection's random challenge with the private half and
 * sends the public half with Mojang's signature, so the relay can check both itself. Mojang's own servers refuse
 * requests from Cloudflare, so nothing here asks them; their public keys are built in by setup.sh and release.sh.
 * No login token ever leaves the game. The name is the client's word (only the uuid is proven).
 *
 * Messages are JSON objects with a "t" type:
 *   server -> client  challenge {serverId}          sent on connect: random text to sign
 *   client -> server  auth {name, uuid, key, expiresAt, keySig, sig}
 *                       key: the account's public key (X.509, base64); expiresAt: its expiry (ms); keySig: Mojang's
 *                       signature of it (base64); sig: SHA256withRSA of serverId with the private key (base64)
 *   server -> client  welcome {uuid, users[]}        everyone already online, as {uuid, name, data}
 *   client -> server  set {data}                     your cosmetics (a JSON object, MAX_DATA bytes at most)
 *   server -> client  update {uuid, name, data}      someone joined or changed theirs
 *   server -> client  leave {uuid}                   someone's last connection closed
 *   server -> client  error {message}
 * A plain "ping" text gets "pong" back without waking the server.
 */

import mojangKeys from "./mojang-keys.json";

export interface Env {
  RELAY: DurableObjectNamespace;
}

const MAX_DATA = 16 * 1024;
const MAX_MESSAGE = MAX_DATA + 1024;
const SET_INTERVAL_MS = 500;

// What each socket remembers, kept through hibernation
interface Attachment {
  serverId: string;
  uuid?: string;
  name?: string;
  lastSet?: number;
}

export default {
  async fetch(req: Request, env: Env): Promise<Response> {
    const url = new URL(req.url);
    if (url.pathname !== "/ws") return new Response("KittyAddon cosmetics relay", { status: 200 });
    if (req.headers.get("Upgrade") !== "websocket") return new Response("Expected a websocket", { status: 426 });
    // One relay for everyone, so every player sees every other player
    return env.RELAY.get(env.RELAY.idFromName("global")).fetch(req);
  },
};

export class Relay implements DurableObject {
  constructor(private ctx: DurableObjectState, private env: Env) {
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  async fetch(_req: Request): Promise<Response> {
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.ctx.acceptWebSocket(server);
    const serverId = randomHex(20);
    server.serializeAttachment({ serverId } satisfies Attachment);
    server.send(JSON.stringify({ t: "challenge", serverId }));
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(ws: WebSocket, raw: string | ArrayBuffer): Promise<void> {
    if (typeof raw !== "string" || raw.length > MAX_MESSAGE) return this.fail(ws, "Message too large");
    let msg: any;
    try { msg = JSON.parse(raw); } catch { return this.fail(ws, "Not JSON"); }
    const att = ws.deserializeAttachment() as Attachment;

    if (msg.t === "auth") {
      if (att.uuid) return;
      const name = String(msg.name ?? "");
      if (!/^[A-Za-z0-9_]{1,16}$/.test(name)) return this.fail(ws, "Bad name", true);
      const problem = await checkIdentity(msg, att.serverId);
      if (problem) return this.fail(ws, problem, true);
      att.uuid = String(msg.uuid).toLowerCase();
      att.name = name;
      ws.serializeAttachment(att);
      const users = [];
      for (const other of this.ctx.getWebSockets()) {
        const o = other.deserializeAttachment() as Attachment;
        if (other === ws || !o.uuid || o.uuid === att.uuid) continue;
        users.push({ uuid: o.uuid, name: o.name, data: (await this.ctx.storage.get(o.uuid)) ?? null });
      }
      ws.send(JSON.stringify({ t: "welcome", uuid: att.uuid, users }));
      return;
    }

    if (!att.uuid) return this.fail(ws, "Not logged in", true);

    if (msg.t === "set") {
      const now = Date.now();
      if (att.lastSet && now - att.lastSet < SET_INTERVAL_MS) return;
      const data = msg.data;
      if (typeof data !== "object" || data === null || Array.isArray(data)) return this.fail(ws, "Bad data");
      if (JSON.stringify(data).length > MAX_DATA) return this.fail(ws, "Cosmetics too large");
      att.lastSet = now;
      ws.serializeAttachment(att);
      await this.ctx.storage.put(att.uuid, data);
      this.broadcast(ws, att.uuid, { t: "update", uuid: att.uuid, name: att.name, data });
    }
  }

  async webSocketClose(ws: WebSocket): Promise<void> { await this.left(ws); }
  async webSocketError(ws: WebSocket): Promise<void> { await this.left(ws); }

  private async left(ws: WebSocket) {
    const att = ws.deserializeAttachment() as Attachment | null;
    if (!att?.uuid) return;
    // The same player can be connected twice (two game windows); only the last one leaving counts
    const still = this.ctx.getWebSockets().some((o) => o !== ws && (o.deserializeAttachment() as Attachment)?.uuid === att.uuid);
    if (still) return;
    await this.ctx.storage.delete(att.uuid);
    this.broadcast(ws, att.uuid, { t: "leave", uuid: att.uuid });
  }

  private broadcast(from: WebSocket, uuid: string, msg: object) {
    const text = JSON.stringify(msg);
    for (const other of this.ctx.getWebSockets()) {
      if (other === from) continue;
      const o = other.deserializeAttachment() as Attachment;
      if (!o.uuid || o.uuid === uuid) continue;
      try { other.send(text); } catch { /* closing */ }
    }
  }

  private fail(ws: WebSocket, message: string, close = false) {
    try { ws.send(JSON.stringify({ t: "error", message })); } catch { /* closing */ }
    if (close) ws.close(4000, message);
  }
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Why [msg] doesn't prove its uuid, or null when it does. */
async function checkIdentity(msg: any, serverId: string): Promise<string | null> {
  const uuid = String(msg.uuid ?? "");
  if (!UUID.test(uuid)) return "Bad uuid";
  const expiresAt = Number(msg.expiresAt);
  if (!Number.isSafeInteger(expiresAt)) return "Your game didn't send its Mojang key";
  if (expiresAt < Date.now()) return "Your Mojang key has expired; restart the game";
  let key: Uint8Array, keySig: Uint8Array, sig: Uint8Array;
  try { key = fromBase64(msg.key); keySig = fromBase64(msg.keySig); sig = fromBase64(msg.sig); } catch { return "Bad key"; }

  // What Mojang signed: the uuid, the expiry, then the key (as Minecraft's ProfilePublicKey.Data does)
  const payload = new Uint8Array(24 + key.length);
  const view = new DataView(payload.buffer);
  payload.set(hexBytes(uuid.replaceAll("-", "")), 0);
  view.setBigInt64(16, BigInt(expiresAt));
  payload.set(key, 24);
  let mojangSigned = false;
  for (const k of mojangKeys.playerCertificateKeys) {
    const pub = await crypto.subtle.importKey("spki", fromBase64(k.publicKey), { name: "RSASSA-PKCS1-v1_5", hash: "SHA-1" }, false, ["verify"]);
    if (await crypto.subtle.verify("RSASSA-PKCS1-v1_5", pub, keySig, payload)) { mojangSigned = true; break; }
  }
  if (!mojangSigned) return "Mojang didn't sign that key";

  let player: CryptoKey;
  try { player = await crypto.subtle.importKey("spki", key, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]); }
  catch { return "Bad key"; }
  if (!(await crypto.subtle.verify("RSASSA-PKCS1-v1_5", player, sig, new TextEncoder().encode(serverId)))) return "Bad signature";
  return null;
}

function fromBase64(s: unknown): Uint8Array {
  if (typeof s !== "string" || s.length > 4096) throw new Error("bad base64");
  return Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
}

function hexBytes(hex: string): Uint8Array {
  return Uint8Array.from(hex.match(/../g)!, (h) => parseInt(h, 16));
}

function randomHex(bytes: number): string {
  const b = new Uint8Array(bytes);
  crypto.getRandomValues(b);
  return Array.from(b, (x) => x.toString(16).padStart(2, "0")).join("");
}
