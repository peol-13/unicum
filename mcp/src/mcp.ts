// Protocollo MCP su "Streamable HTTP" senza sessione: ogni POST è un messaggio JSON-RPC e la risposta è JSON.
// Niente librerie: servono solo initialize, tools/list, tools/call e ping.

import { Env, getMeta } from "./store";
import { TOOLS, ToolError, setZone } from "./tools";

const VERSIONS = ["2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"];
const SERVER_VERSION = "0.1.0";

const INSTRUCTIONS = `Server di UNICUM, l'app che riunisce alimentazione, allenamenti, sonno e recupero dell'utente.
- Comincia da 'panoramica': dice fin quando arrivano i dati e il profilo.
- I dati sono una copia mandata dall'app: aggiornati all'ultima sincronizzazione, non in tempo reale.
- Per incroci (sonno, cibo, allenamenti, HRV) prendi 'giorni' e 'allenamenti' dello stesso periodo.
- Le scritture sono richieste: l'utente le conferma nell'app. Dillo all'utente dopo averle fatte.
- Non fare diagnosi mediche. Date in formato aaaa-mm-gg, energia in kcal, distanze in km, pesi in kg.`;

interface RpcRequest {
  jsonrpc: "2.0";
  id?: string | number | null;
  method: string;
  params?: Record<string, unknown>;
}

function result(id: RpcRequest["id"], value: unknown) {
  return { jsonrpc: "2.0", id, result: value };
}

function error(id: RpcRequest["id"], code: number, message: string) {
  return { jsonrpc: "2.0", id: id ?? null, error: { code, message } };
}

async function handle(env: Env, owner: string, msg: RpcRequest): Promise<unknown | null> {
  if (!msg || msg.jsonrpc !== "2.0" || typeof msg.method !== "string") return error(msg?.id, -32600, "Invalid Request");
  const isNotification = msg.id === undefined;
  if (isNotification) return null; // notifications/initialized, cancelled, ...
  switch (msg.method) {
    case "initialize": {
      const asked = msg.params?.protocolVersion;
      const version = typeof asked === "string" && VERSIONS.includes(asked) ? asked : VERSIONS[0];
      return result(msg.id, {
        protocolVersion: version,
        capabilities: { tools: { listChanged: false } },
        serverInfo: { name: "unicum", title: "UNICUM", version: SERVER_VERSION },
        instructions: INSTRUCTIONS,
      });
    }
    case "ping":
      return result(msg.id, {});
    case "tools/list":
      return result(msg.id, {
        tools: TOOLS.map(({ name, title, description, inputSchema, annotations }) => ({
          name,
          title,
          description,
          inputSchema,
          annotations: { title, ...annotations },
        })),
      });
    case "tools/call": {
      const name = msg.params?.name;
      const tool = TOOLS.find((t) => t.name === name);
      if (!tool) return error(msg.id, -32602, `Strumento sconosciuto: ${String(name)}`);
      const args = (msg.params?.arguments ?? {}) as Record<string, unknown>;
      try {
        setZone((await getMeta<{ timeZone?: string }>(env, owner, "sync"))?.timeZone);
        const value = await tool.run(env, owner, args);
        return result(msg.id, { content: [{ type: "text", text: JSON.stringify(value) }] });
      } catch (e) {
        // Errori degli argomenti: li vede l'AI, che può correggersi
        const text = e instanceof ToolError ? e.message : "Errore interno del server";
        if (!(e instanceof ToolError)) console.error(e);
        return result(msg.id, { content: [{ type: "text", text }], isError: true });
      }
    }
    case "resources/list":
      return result(msg.id, { resources: [] });
    case "prompts/list":
      return result(msg.id, { prompts: [] });
    default:
      return error(msg.id, -32601, `Metodo non supportato: ${msg.method}`);
  }
}

export async function handleMcp(request: Request, env: Env, owner: string): Promise<Response> {
  if (request.method !== "POST") {
    // Niente flusso SSE dal server: i client MCP lo accettano con 405
    return new Response("Method Not Allowed", { status: 405, headers: { Allow: "POST" } });
  }
  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return Response.json(error(null, -32700, "Parse error"), { status: 400 });
  }
  const batch = Array.isArray(body);
  const messages = (batch ? body : [body]) as RpcRequest[];
  const replies = (await Promise.all(messages.map((m) => handle(env, owner, m)))).filter((r) => r !== null);
  if (replies.length === 0) return new Response(null, { status: 202 });
  return Response.json(batch ? replies : replies[0]);
}
