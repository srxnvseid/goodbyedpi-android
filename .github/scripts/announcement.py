"""Turns the "Publish notification" form (environment variables) into announcement.json."""
import json
import os
import sys
import time


def build(env, now):
    if env.get("ACTION") == "withdraw":
        return {}
    get = lambda key: env.get(key, "").strip()
    title = {l: get("TITLE_" + l.upper()) for l in ("az", "en", "ru")}
    text = {l: get("TEXT_" + l.upper()) for l in ("az", "en", "ru")}
    if not title["az"] or not text["az"]:
        sys.exit("Title and text in Azerbaijani are required.")
    for lang in ("en", "ru"):
        if bool(title[lang]) != bool(text[lang]):
            sys.exit(f"Fill in both title and text for '{lang}', or leave both empty.")
    if max(map(len, title.values())) > 100 or max(map(len, text.values())) > 1000:
        sys.exit("Too long: at most 100 characters for a title and 1000 for a text.")
    url = get("URL")
    if url and not url.startswith("https://"):
        sys.exit("The link must start with https://")
    days = get("DAYS") or "3"
    if not days.isdigit() or not 1 <= int(days) <= 30:
        sys.exit("Days must be a number from 1 to 30.")
    # The id only has to grow: phones show each id once.
    return {"id": now, "expires_at": now + int(days) * 86400, "url": url, "title": title, "text": text}


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    print(json.dumps(build(os.environ, int(time.time())), ensure_ascii=False, indent=2))
