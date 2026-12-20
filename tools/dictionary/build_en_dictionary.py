#!/usr/bin/env python3
"""Build the offline English dictionary used by Reader Dict.

Input: Wiktextract JSONL for English Wiktionary (kaikki.org), read from stdin.
Output: a compact SQLite database.

Tables
  entry(id, word, key, pos, ipa, senses)
      key    = lower-cased word, used for lookups
      senses = JSON list of {"g": gloss, "t": [labels], "e": example?}
  form(form_key, word)
      maps an inflected or alternative form (lower-cased) to its headword,
      e.g. "deathbeds" -> "deathbed", "went" -> "go".

Data: English Wiktionary via Wiktextract/kaikki.org, CC BY-SA 4.0 and GFDL.
"""
import json
import sqlite3
import sys

SKIP_FORM_TAGS = {"table-tags", "inflection-template", "class", "romanization", "canonical"}
SKIP_LABELS = {"form-of", "alt-of"}
MAX_EXAMPLE = 200


def main(out_path: str) -> None:
    db = sqlite3.connect(out_path)
    db.executescript(
        """
        PRAGMA journal_mode = OFF;
        PRAGMA synchronous = OFF;
        CREATE TABLE entry(
            id INTEGER PRIMARY KEY,
            word TEXT NOT NULL,
            key TEXT NOT NULL,
            pos TEXT,
            ipa TEXT,
            senses TEXT NOT NULL
        );
        CREATE TABLE form(
            form_key TEXT NOT NULL,
            word TEXT NOT NULL,
            PRIMARY KEY(form_key, word)
        ) WITHOUT ROWID;
        CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
        """
    )
    entries = forms = lines = 0
    for line in sys.stdin:
        lines += 1
        try:
            e = json.loads(line)
        except json.JSONDecodeError:
            continue
        if e.get("lang_code") != "en":
            continue
        word = e.get("word")
        if not word:
            continue
        key = word.lower()

        senses = []
        for s in e.get("senses", []):
            for target in s.get("form_of", []) + s.get("alt_of", []):
                t = target.get("word")
                if t and t.lower() != key:
                    db.execute("INSERT OR IGNORE INTO form VALUES (?, ?)", (key, t))
                    forms += 1
            if "form_of" in s or "alt_of" in s:
                continue
            glosses = s.get("glosses") or []
            if not glosses:
                continue
            sense = {"g": glosses[-1]}
            labels = [t for t in s.get("tags", []) if t not in SKIP_LABELS]
            labels += [q for q in [s.get("qualifier")] if q]
            if labels:
                sense["t"] = labels
            for ex in s.get("examples", []):
                text = ex.get("text", "")
                if text and len(text) <= MAX_EXAMPLE:
                    sense["e"] = text
                    break
            senses.append(sense)

        for f in e.get("forms", []):
            form = f.get("form")
            if not form or SKIP_FORM_TAGS & set(f.get("tags", [])):
                continue
            if form.lower() != key:
                db.execute("INSERT OR IGNORE INTO form VALUES (?, ?)", (form.lower(), word))
                forms += 1

        if not senses:
            continue
        ipa = next((x["ipa"] for x in e.get("sounds", []) if "ipa" in x), None)
        db.execute(
            "INSERT INTO entry(word, key, pos, ipa, senses) VALUES (?, ?, ?, ?, ?)",
            (word, key, e.get("pos"), ipa, json.dumps(senses, ensure_ascii=False, separators=(",", ":"))),
        )
        entries += 1
        if entries % 100000 == 0:
            print(f"{entries} entries, {forms} forms, {lines} lines", file=sys.stderr, flush=True)

    db.execute("CREATE INDEX entry_key ON entry(key)")
    db.execute("INSERT INTO meta VALUES ('schema', '1')")
    db.execute("INSERT INTO meta VALUES ('source', 'English Wiktionary via kaikki.org (CC BY-SA 4.0, GFDL)')")
    db.commit()
    db.execute("VACUUM")
    db.close()
    print(f"done: {entries} entries, {forms} forms from {lines} lines", file=sys.stderr)


if __name__ == "__main__":
    main(sys.argv[1])
