"""Writes GS1 Digital Link URIs, one per line, for harness-uri.c.

About half are correct; the others have AIs in the wrong place, missing partners or one changed
character. Usage: python3 gen_uri.py DICTIONARY [seed] [count] | ./ref-uri > reference-uris.txt
"""
import random
import re
import sys

rnd = random.Random(int(sys.argv[2]) if len(sys.argv) > 2 else 1)
count = int(sys.argv[3]) if len(sys.argv) > 3 else 2000
ALNUM = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
CSET82 = "!\"%&'()*+,-./0123456789:;<=>?ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz"
SETS = {"N": "0123456789", "X": CSET82, "Y": ALNUM + "#-/", "Z": ALNUM + "-_"}

ais = {}
for line in open(sys.argv[1], encoding="utf-8"):
    m = re.match(r"(\d{2,4})(?:-(\d{2,4}))?\s+(.*?)\s*(#.*)?$", line)
    if not m:
        continue
    tokens = m[3].split()
    specs = [re.match(r"\[?([NXYZ])(\.\.)?(\d+)\]?((?:,\w+)*)$", t) for t in tokens]
    first, last = m[1], m[2] or m[1]
    for n in range(int(first), int(last) + 1):
        ais[str(n).zfill(len(first))] = ([s.groups() + (s[0][0] == "[",) for s in specs if s], tokens)


def csum(body):
    return body + str(-sum(int(c) * (3 if i % 2 == 0 else 1) for i, c in enumerate(reversed(body))) % 10)


def part(kind, variable, length, linters):
    n = rnd.randint(1, min(int(length), 12)) if variable else int(length)
    text = "".join(rnd.choice(SETS[kind] if rnd.random() < 0.2 else SETS[kind][:36]) for _ in range(n))
    if "csum" in linters.split(","):
        return csum(text[:-1])
    if "yymmd" in linters:
        return f"{rnd.randint(24, 30)}{rnd.randint(1, 12):02d}{rnd.randint(1, 28):02d}"
    if "pieceoftotal" in linters:
        return "0103"
    if "iso4217" in linters or "iso3166" in linters:
        return "124"
    if "zero" in linters.split(","):
        return "0"
    if "gcppos1" in linters and kind != "N":
        return "9506000" + text
    return text


def value(ai):
    out = ""
    for kind, variable, length, linters, optional in ais[ai][0]:
        if optional and rnd.random() < 0.5:
            break
        out += part(kind, variable, length, linters)
        if ai == "7007":  # one date; gs1-parse also refuses a period that ends before it starts, the engine does not
            break
    return out


def encode(text, query):
    """Encodes what has to be encoded, now and then a little more or a little less."""
    out = ""
    for c in text:
        plain = c.isalnum() or c in "-._" or (c == "+" and not query and rnd.random() < 0.5)
        if c not in ";&" and rnd.random() < 0.02:
            plain = not plain
        out += c if plain else rnd.choice(["%%%02X", "%%%02x"]) % ord(c)
    return out


def orders(ai):
    for t in ais[ai][1]:
        if t.startswith("dlpkey"):
            return [o.split(",") if o else [] for o in t[7:].split("|")]
    return []


KEYS = [ai for ai in ais if orders(ai)]
ATTRIBUTES = [ai for ai in ais if "?" in ais[ai][1][0]]
COMMON = ["10", "11", "15", "17", "21", "22", "37", "30", "02", "3103", "3922", "99", "240", "8020", "7040", "235", "01"]


def uri():
    key = rnd.choice(KEYS + ["01"] * 12 + ["00"] * 4)
    path = [key] + [q for q in rnd.choice(orders(key)) if rnd.random() < 0.5]
    if key == "415" and rnd.random() < 0.8:
        path = ["415", "8020"]
    if rnd.random() < 0.08:
        path.insert(rnd.randint(1, len(path)), rnd.choice(COMMON))
    if rnd.random() < 0.06:
        rnd.shuffle(path)
    query = rnd.sample(ATTRIBUTES, rnd.choice([0, 0, 1, 2])) if rnd.random() < 0.5 else []
    if rnd.random() < 0.5:
        query += rnd.sample(["11", "15", "17", "3103", "99", "240"], rnd.randint(1, 3))
    if rnd.random() < 0.1:
        query.append(rnd.choice(COMMON))
    if key == "00" and rnd.random() < 0.5:
        query += ["02", "37"]
    if len(set(query)) < len(query) and rnd.random() < 0.8:
        query = list(dict.fromkeys(query))
    u = rnd.choice(["https://id.gs1.org", "http://example.com", "HTTPS://EXAMPLE.COM:8080", "https://example.com/shop/a",
                    "https://example.com/01/x", "https://[2001:db8::1]"])
    u += "".join(f"/{ai}/{encode(value(ai), False)}" for ai in path)
    params = [f"{ai}={encode(value(ai), True)}" for ai in query]
    if rnd.random() < 0.15:
        params.insert(rnd.randint(0, len(params)), rnd.choice(["linkType=gs1:pip", "lang", "", "x=", "236=1", "23P=1", "10"]))
    if params:
        u += "?" + "&".join(params)
    if rnd.random() < 0.05:
        u += rnd.choice(["#", "#top", "/", "?", "&"])
    if rnd.random() < 0.15:
        i = rnd.randrange(u.index("//") + 2, len(u))  # without the scheme it is not a URI at all
        u = u[:i] + rnd.choice(["", rnd.choice("0A/%=&?#+@ ^~")]) + u[i + rnd.randint(0, 1):]
    return u


print("\n".join(uri() for _ in range(count)))
