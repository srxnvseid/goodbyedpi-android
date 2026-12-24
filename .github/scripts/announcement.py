"""Turns the "Publish notification" form (environment variables) into announcement.json."""
import json
import os
import sys
import time

DAYS = 3  # phones that check later than this do not show the message


def build(env, now):
    title = env.get("TITLE", "").strip()
    text = env.get("TEXT", "").strip()
    if not title and not text:
        return {}  # takes the current message back
    if not title or not text:
        sys.exit("Fill in both the title and the text, or leave both empty to take the message back.")
    if len(title) > 100 or len(text) > 1000:
        sys.exit("Too long: at most 100 characters for the title and 1000 for the text.")
    # The id only has to grow: phones show each id once. The app shows "az" in every language.
    return {"id": now, "expires_at": now + DAYS * 86400, "url": "", "title": {"az": title}, "text": {"az": text}}


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    print(json.dumps(build(os.environ, int(time.time())), ensure_ascii=False, indent=2))
