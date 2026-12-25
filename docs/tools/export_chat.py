import json, sys

# usage: export_chat.py <transcript.jsonl> <out.md>  -> readable user/assistant text, no tool output
src, out = sys.argv[1], sys.argv[2]
with open(src, encoding="utf-8") as f, open(out, "w", encoding="utf-8") as o:
    o.write("# Экспорт переписки (только тексты пользователя и ассистента, без вывода инструментов)\n")
    for line in f:
        try:
            d = json.loads(line)
        except Exception:
            continue
        t = d.get("type")
        ts = (d.get("timestamp") or "")[:19].replace("T", " ")
        content = (d.get("message") or {}).get("content")
        if t == "user":
            texts = [content] if isinstance(content, str) else [c.get("text", "") for c in content or [] if c.get("type") == "text"]
            for txt in texts:
                if not txt.strip() or txt.startswith("<task-notification>") or "<local-command" in txt or "<command-name>" in txt:
                    continue
                if txt.startswith("Base directory for this skill"):
                    txt = "[загружен skill apk-analysis]"
                o.write(f"\n---\n\n### 👤 Пользователь  `{ts}`\n\n{txt.strip()}\n")
        elif t == "assistant" and isinstance(content, list):
            texts = [c["text"] for c in content if c.get("type") == "text" and c["text"].strip()]
            if texts:
                o.write(f"\n### 🤖 Ассистент  `{ts}`\n\n" + "\n\n".join(x.strip() for x in texts) + "\n")
