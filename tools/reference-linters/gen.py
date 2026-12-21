"""Writes linter test inputs, one "linter<TAB>input" per line, for harness.c.

Mostly edge cases and random near-valid values, so both the passing and the failing
branches of every linter are hit. Usage: python3 gen.py [seed] | ./ref > reference-linters.txt
"""
import random
import string
import sys

rnd = random.Random(int(sys.argv[1]) if len(sys.argv) > 1 else 1)
D = string.digits
CSET82 = "!\"%&'()*+,-./0123456789:;<=>?ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz"
CSET32 = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
PRIMES = [p for p in range(2, 600) if all(p % d for d in range(2, p))][:99]
out = []


def emit(linter, values):
    for v in values:
        assert "\t" not in v and "\n" not in v
        out.append(f"{linter}\t{v}")


def digits(n):
    return "".join(rnd.choice(D) for _ in range(n))


def mutate(v):
    """Deletes, replaces or appends one character, or cuts the value short."""
    if not v:
        return rnd.choice(D)
    i = rnd.randrange(len(v))
    k = rnd.randrange(4)
    if k == 0:
        return v[:i] + v[i + 1:]
    if k == 1:
        return v[:i] + rnd.choice(D) + v[i + 1:]
    if k == 2:
        return v + rnd.choice(D)
    return v[:i]


for name in ("hh", "mi", "ss"):
    emit(name, [f"{n:02d}" for n in range(100)] + ["", "1", "123", "1a", "a1"])
emit("hyphen", ["", "-", "--", "+", "a", "-+", " -"])
emit("winding", list(D) + ["", "00", "a"])
emit("iso5218", list(D) + ["", "10", "a"])
emit("nozeroprefix", ["", "0", "1", "10", "01", "1a", "a1"] + [digits(rnd.randint(1, 12)) for _ in range(60)])
emit("hasnondigit", ["", "0", "123", "12a", "a", "-", "1-2"] + [digits(rnd.randint(1, 8)) + rnd.choice(["", "A", "x"]) for _ in range(40)])
emit("importeridx", [chr(c) for c in range(33, 127) if chr(c) != "\t"] + ["", "ab", "1-"])
emit("mediatype", [f"{n:02d}" for n in range(100)] + ["", "1", "100", "0a", "A1"])

alnum = string.ascii_uppercase + D
emit("packagetype", ["", "PX", "px", "PLT", "PALLET", "8", "9", "0", "X3", "X4", "RB4"]
     + [a + b for a in [""] + list(alnum) for b in alnum]
     + ["".join(rnd.choice(alnum) for _ in range(3)) for _ in range(400)])

for name, top in (("latitude", 1800000000), ("longitude", 3600000000)):
    emit(name, ["0000000000", f"{top:010d}", f"{top + 1:010d}", "9999999999", "123456789", "12345678901", "12345678a0"]
         + [f"{rnd.randint(0, 9999999999):010d}" for _ in range(60)]
         + [f"{rnd.randint(top - 50, top + 50):010d}" for _ in range(20)])

emit("pcenc", ["", "%", "%2", "%20", "%2g", "%G0", "A%", "A%41B", "%%41", "%41%", "100%"]
     + ["".join(rnd.choice("A%0F9gz") for _ in range(rnd.randint(1, 8))) for _ in range(200)])

emit("pieceoftotal", ["", "1", "11", "0102", "0302", "0002", "0100", "0202", "1a", "012", "000000"]
     + [digits(rnd.choice([2, 4, 6, 3])) for _ in range(200)])

emit("posinseqslash", ["", "/", "1/", "/1", "1/1", "1/2", "2/1", "0/1", "1/0", "01/2", "1/02", "9/10", "10/9",
                       "1/2/3", "a/1", "1/a", "12/12", "13/12"]
     + [digits(rnd.randint(1, 2)) + "/" + digits(rnd.randint(1, 2)) for _ in range(150)]
     + ["".join(rnd.choice("012/9a") for _ in range(rnd.randint(1, 5))) for _ in range(60)])


def check_pair(body):
    n = len(body) + 2
    s = sum(CSET82.index(c) * PRIMES[n - 3 - i] for i, c in enumerate(body)) % 1021
    return body + CSET32[s >> 5] + CSET32[s & 31]


gmns = [check_pair(digits(7) + "".join(rnd.choice(CSET82) for _ in range(rnd.randint(0, 16)))) for _ in range(100)]
emit("csumalpha", ["", "2", "22", "23", "1987654Ad4X4bL5ttr2310c2K", "x" * 99 + "22", "x" * 100 + "22"]
     + gmns + [mutate(g) for g in gmns] + [g[:-2] + rnd.choice(CSET32) + rnd.choice(CSET32) for g in gmns[:50]])


def iban(country, bban):
    s = bban + country + "00"
    n = int("".join(str(int(c, 36)) for c in s))
    return f"{country}{98 - n % 97:02d}{bban}"


countries = ["DE", "GB", "FR", "NL", "TR", "CA", "XK", "AA", "ZZ", "de"]
ibans = [iban(rnd.choice(countries[:7]), "".join(rnd.choice(alnum) for _ in range(rnd.randint(7, 30)))) for _ in range(120)]
emit("iban", ["", "DE", "DE89", "DE89370400440532013000", "GB82WEST12345698765432", "de89370400440532013000",
              "AA89370400440532013000", "DE89 3704 0044 0532 0130 00", "GB82WEST1234", "GB82WES"]
     + ibans + [mutate(i) for i in ibans] + [i.lower() for i in ibans[:10]]
     + [rnd.choice(countries) + digits(2) + digits(rnd.randint(5, 32)) for _ in range(40)])


def vli(lo, hi, add):
    n = rnd.randint(lo, hi)
    return str(n) + digits(n + add)


def coupon():
    s = vli(0, 6, 6) + digits(6) + vli(1, 5, 0) + vli(1, 5, 0) + rnd.choice("012349") + digits(3)
    if rnd.random() < 0.4:
        s += "1" + rnd.choice("0123") + vli(1, 5, 0) + rnd.choice("012349") + digits(3)
        s += "9" if rnd.random() < 0.3 else vli(0, 6, 6)
    if rnd.random() < 0.4:
        s += "2" + vli(1, 5, 0) + rnd.choice("012349") + digits(3)
        s += "9" if rnd.random() < 0.3 else vli(0, 6, 6)
    exp = None
    if rnd.random() < 0.5:
        exp = f"{rnd.randint(24, 30):02d}{rnd.randint(1, 12):02d}{rnd.randint(1, 28):02d}"
        s += "3" + exp
    if rnd.random() < 0.5:
        s += "4" + f"{rnd.randint(24, 30):02d}{rnd.randint(1, 12):02d}{rnd.randint(1, 28):02d}"
    if rnd.random() < 0.4:
        s += "5" + vli(0, 9, 6)
    if rnd.random() < 0.4:
        s += "6" + vli(1, 7, 6)
    if rnd.random() < 0.3:
        s += "9" + rnd.choice("01256") + rnd.choice("012") + rnd.choice(D) + rnd.choice("01")
    return s


coupons = [coupon() for _ in range(300)]
emit("couponcode", ["", "0", "7", "0061414", "0061414123456250110003261231", "00614141234562501100032613314261201",
                    "0061414123456250110003261231X"]
     + coupons + [mutate(c) for c in coupons for _ in range(2)])
offers = [rnd.choice("01") + vli(0, 6, 6) + digits(6) + vli(0, 9, 6) for _ in range(150)]
emit("couponposoffer", ["", "0", "2", "0012345612345601234567"] + offers + [mutate(o) for o in offers for _ in range(2)])

emit("iso3166alpha2", [a + b for a in string.ascii_uppercase for b in string.ascii_uppercase] + ["", "C", "CAN", "ca"])
emit("iso3166", [f"{n:03d}" for n in range(1000)])
emit("iso3166999", [f"{n:03d}" for n in range(1000)])

print("\n".join(out))
