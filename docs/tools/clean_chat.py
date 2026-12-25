"""Builds a shareable chat log from a Claude Code transcript.

usage: clean_chat.py <transcript.jsonl> <out_dir> [secret ...]
Writes chat_clean.jsonl (timestamp, role, text / tool calls / tool output) and CHAT_EXPORT.md.
Drops account/session metadata, model thinking, images; redacts emails, tokens, base64 blobs,
bssids and every extra [secret] string given on the command line (Wi-Fi name, device serial...).
"""
import json, re, sys, os

src, out_dir, secrets = sys.argv[1], sys.argv[2], sys.argv[3:]
os.makedirs(out_dir, exist_ok=True)
MAX_TOOL_OUTPUT = 8000

REDACTIONS = [
    (re.compile(r"<system-reminder>.*?</system-reminder>", re.S), ""),
    (re.compile(r"[\w.+-]+@(?!anthropic\.com)[\w-]+\.[\w.]+"), "[email]"),
    (re.compile(r"Authorization=\[[^\]]*\]?"), "Authorization=[token]"),
    (re.compile(r"[A-Za-z0-9+/=]{300,}"), "[base64]"),
    (re.compile(r"bssid: [0-9a-f:*]+"), "bssid: [bssid]"),
] + [(re.compile(re.escape(s)), "[redacted]") for s in secrets if s]

def clean(text):
    for rx, repl in REDACTIONS:
        text = rx.sub(repl, text)
    return text.strip()

def block_text(block):
    c = block.get("content")
    if isinstance(c, str):
        return c
    if isinstance(c, list):
        return "\n".join(x.get("text", "[image]" if x.get("type") == "image" else "") for x in c)
    return ""

records = []
with open(src, encoding="utf-8") as f:
    for line in f:
        try:
            d = json.loads(line)
        except Exception:
            continue
        role = d.get("type")
        if role not in ("user", "assistant"):
            continue
        content = (d.get("message") or {}).get("content")
        ts = (d.get("timestamp") or "")[:19].replace("T", " ")
        blocks = [{"type": "text", "text": content}] if isinstance(content, str) else (content or [])
        for b in blocks:
            t = b.get("type")
            if t == "text":
                txt = clean(b.get("text", ""))
                if not txt or txt.startswith("<local-command") or txt.startswith("<command-"):
                    continue
                if txt.startswith("Base directory for this skill"):
                    txt = "[skill apk-analysis loaded]"
                records.append({"time": ts, "role": role, "kind": "text", "text": txt})
            elif t == "tool_use":
                inp = json.loads(clean(json.dumps(b.get("input", {}), ensure_ascii=False)))
                records.append({"time": ts, "role": role, "kind": "tool_call", "tool": b.get("name"), "input": inp})
            elif t == "tool_result":
                out = clean(block_text(b))
                if len(out) > MAX_TOOL_OUTPUT:
                    out = out[:MAX_TOOL_OUTPUT] + f"\n...[truncated, {len(out)} chars]"
                records.append({"time": ts, "role": "tool", "kind": "tool_output", "text": out})
            elif t == "image":
                records.append({"time": ts, "role": role, "kind": "image", "text": "[image]"})

with open(os.path.join(out_dir, "chat_clean.jsonl"), "w", encoding="utf-8") as o:
    for r in records:
        o.write(json.dumps(r, ensure_ascii=False) + "\n")

with open(os.path.join(out_dir, "CHAT_EXPORT.md"), "w", encoding="utf-8") as o:
    o.write("# Переписка (тексты пользователя и ассистента, без вывода команд)\n")
    for r in records:
        if r["kind"] != "text":
            continue
        who = "👤 Пользователь" if r["role"] == "user" else "🤖 Ассистент"
        o.write(f"\n---\n\n### {who}  `{r['time']}`\n\n{r['text']}\n")

print(len(records), "records")
