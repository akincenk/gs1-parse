# gs1-parse

[![CI](https://github.com/akincenk/gs1-parse/actions/workflows/ci.yml/badge.svg)](https://github.com/akincenk/gs1-parse/actions/workflows/ci.yml)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/akincenk/gs1-parse/badge)](https://scorecard.dev/viewer/?uri=github.com/akincenk/gs1-parse)

Kotlin library and command line tool that reads GS1 barcode data (GS1-128, GS1 DataMatrix,
GS1 QR Code, GS1 DataBar) and GS1 Digital Link web addresses, and turns it into checked, typed values: GTINs and SSCCs with their
check digit verified, dates with the right century, weights and prices with the decimal point
in place, counts as numbers.

```
$ gs1-parse "(01)09506000134352(17)280200(3103)001250(10)AB12"
scan: (01)09506000134352(17)280200(3103)001250(10)AB12
  (01) GTIN: 09506000134352
  (17) USE BY or EXPIRY: 2028-02-29 (no day given, end of month)
  (3103) NET WEIGHT (kg): 1.250 kg
  (10) BATCH/LOT: AB12
  valid
```

## Who it is for

Developers who write receiving, picking, inventory or pharmacy scanning software on the JVM and
need to read what a scanner sends from a case label or a DataMatrix code, without native code.
It also helps when you are debugging a scanner setup: the CLI shows exactly where a scan breaks
(missing separator, bad check digit, impossible date).

## What it does

- Reads raw scanner output: optional symbology identifier (`]C1`, `]d2`, `]Q3`, `]e0`, `]J1`),
  element strings separated by the GS character (ASCII 29, what scanners send for FNC1).
- Reads EAN-13, UPC, EAN-8 and ITF-14 scans when the scanner sends the symbology identifier
  (`]E0`, `]E4`, `]I1`): `]E09506000134352` gives `(01) 09506000134352`, padded to 14 digits and with
  the check digit verified. Numbers that a store or country uses for its own purposes (prefixes 02, 04
  and 20 to 29, such as price labels from a deli scale), coupons and refund receipts are refused, because
  they are not GTINs. Without the identifier, bare digits are read as an element string. Scans with an
  add-on symbol (`]E1`, `]E2`, `]E3`) are not read.
- Reads the bracketed form printed under barcodes, `(01)09506000134352(10)AB12`. A literal `(`
  inside a value is written `\(`.
- Reads GS1 Digital Link URIs, the web addresses in newer QR codes:
  `https://id.gs1.org/01/09506000134352/10/AB12?17=280531` gives the same result as
  `(01)09506000134352(10)AB12(17)280531`. Any domain and any path before the key are fine, and
  parameters that are not AIs (`linkType`) are ignored. The order of the AIs in the path, and which
  ones may follow the `?`, are checked. Compressed links are not read, nor the old `/gtin/` spelling,
  nor a GTIN shorter than 14 digits, which the standard dropped. Same pass or fail as the GS1 Syntax
  Engine on 100,000 generated URIs, apart from the company prefix checks named below and the
  period check of (7007), which the engine does not have. `;` between parameters is accepted as the
  standard says; the engine only knows `&`.
- Knows every Application Identifier in the official
  [GS1 Barcode Syntax Dictionary](https://github.com/gs1/gs1-syntax-dictionary), which is bundled
  as a resource. Lengths, character sets and optional parts come from that file, not from a
  hand-made table.
- Checks: GS1 mod-10 check digits, dates (`YYMMDD`, day `00` where allowed), times, ISO 4217
  currency codes, ISO 3166 alpha-2 country codes, yes/no and non-zero flags, maximum lengths,
  character sets 82 and 39, the same AI twice with different values.
- Checks the pairing rules from the dictionary: (02) needs (37), (10) needs a GTIN, (01) must
  not appear with (02), and so on. GS1 applies these to all barcodes on an item together:
  `Gs1.parseItem` (`--item` in the CLI) checks them over all scans of one item, and also that an
  AI has the same value in each of them. When you only have one barcode of several, turn the
  pairing rules off with `ParseOptions(checkAssociations = false)` or `--no-associations`.
- Typed values: `Date` (century from the GS1 sliding window rule), `DateTime`, `Decimal` with
  unit for (31nn)-(36nn) measures and (39nn) amounts and prices, `Money` with currency for (391n)
  and (393n), `Count` for (30) and (37), `DateRange` for a harvest period (7007), temperatures
  (4330)-(4333) as `Decimal` in °F or °C, `PostalCode` with country for (421), `PieceOfTotal` for
  (8006) and (8026), `GeoPoint` in degrees for (4309), `Text` for everything else.
- Decodes the percent-encoded address and name AIs, such as (4300) and (7253), as UTF-8: `%20` and
  `+` are a space, as the General Specifications define. `raw` keeps the data as scanned.
- Warns when a fixed-length AI that is not in the predefined-length table, such as (422), is not
  followed by a separator.
- Checks ISO 3166 numeric country codes, such as (422) ORIGIN, against the 249 codes the GS1
  Syntax Engine accepts; `999` only where the dictionary allows it (7030 to 7039).
- Never throws on bad input. Every problem comes back with its position in the scan.

- Every other content check the dictionary names: hours, minutes and seconds in (8008), the
  minus sign of (4330)-(4333) temperatures, piece of total in (8006) and (8026), percent
  encoding in the ship-to and return-to address AIs, GEO latitude and longitude in (4309),
  package type codes in (7041), the IBAN check digits in (8007), the alphanumeric check pair of
  (8013) GMN and (8014) MUDI, importer index in (7040), and the North American coupon fields in
  (8110) and (8112). Each one gives the same pass or fail as the GS1 Syntax Engine linter of the
  same name on about 47,000 generated values (see `tools/reference-linters`).

Company prefix position checks (`gcppos1`, `gcppos2`) need GS1's prefix allocation data and are
skipped. A linter name that this library does not know, for example from a newer dictionary
loaded with `Gs1Dictionary.parse`, is listed per element as `notChecked`, so nothing passes
silently. See [ROADMAP.md](ROADMAP.md).

One limit no parser can fix: when a scanner drops the separator after a variable-length field,
the next AI becomes part of that field. `10AB12` followed by `15270115` without GS reads as batch
`AB1215270115`. The data is still valid, so it is kept as scanned, but a warning says
`(10) may contain (15) 270115; was a separator lost?`. The warning only fires when the end of the
value parses as complete elements and the first of them passes a date or check digit test, so
a lost separator before (21), (20) or a measure such as (3103) is not reported.

## Stack

Kotlin 2.4 on the JVM (Java 17 or newer), Gradle 9 with the wrapper, kotlin.test with JUnit 5.
No runtime dependencies besides the Kotlin standard library.

## How to run

Needs a JDK 17 or newer.

```sh
./gradlew test          # run the tests
./gradlew installDist   # build the CLI into build/install/gs1-parse
build/install/gs1-parse/bin/gs1-parse --help
```

Parse one or more scans, or pipe a scan log, one scan per line:

```sh
gs1-parse "]C10109506000134352" "(00)106141411234567897"
gs1-parse --today 2026-11-21 < examples/receiving-dock-scans.txt
gs1-parse --item "(00)106141410000000019" "(02)10614141000453(37)48"   # two barcodes on one pallet label
gs1-parse --item < examples/pallet-labels.txt   # a blank line ends an item
gs1-parse --json "(415)9520123456788(8020)1234567890(3912)1241999"   # payment slip: pay to, reference, amount
gs1-parse "https://id.gs1.org/01/09506000134352/10/AB12?17=280531"   # GS1 Digital Link; quote it, & and ? mean something to the shell
gs1-parse --sep '^' '010950600013435210AB12^17280531'  # scanner sends ^ for FNC1
gs1-parse --sep '{GS}' '010950600013435210AB12{GS}17280531'  # scanner sends a text marker
```

Without `--sep`, a `^`, `~`, `|` or `{` inside a value is reported with a hint to set it as the
separator. A marker made only of letters and digits is refused, since it would match GS1 data.
Error positions always refer to the scan as given.

The `--json` line prints one JSON object per scan:

```json
{"valid":true,"elements":[{"ai":"415","title":"PAY TO","raw":"9520123456788","type":"text"},{"ai":"8020","title":"REF No.","raw":"1234567890","type":"text"},{"ai":"3912","title":"AMOUNT","raw":"1241999","type":"money","value":"19.99","currencyNumeric":"124","currency":"CAD"}],"errors":[],"warnings":[]}
```

Text gets a `value` field only when decoding changed it, so `raw` is the text when `value` is missing.
Characters outside ASCII are written as `\u` escapes.

`--csv` prints a table for a spreadsheet, one row per element, error and warning:

```
scan,type,ai,title,raw,value,unit,position,message,input
1,element,3103,NET WEIGHT (kg),001250,1.250,kg,,,(01)09506000134352(3103)001250
```

It is UTF-8 with a byte order mark, which Excel needs to show `°C` and accents. A text that starts with
`=`, `+`, `-` or `@` gets an apostrophe in front, so that a scanned value cannot run as a formula. The same
happens after a `;`, where Excel starts a new cell in countries with a decimal comma. Import the
`ai` and `raw` columns as text, or the spreadsheet drops leading zeros. With `--item` the first column is the item number.

With `--item`, `--json` prints one object per item, `{"valid":true,"scans":[...]}`, with the objects above
in `scans`.

Exit status is 0 when every scan is valid, 1 when at least one is not, 2 for usage errors.

As a library (not published to a repository yet, see the roadmap; build the jar with
`./gradlew jar` for now):

```kotlin
val r = Gs1.parse("]d2" + "0109506000134352" + "17280531" + "10B7731" + Gs1.GS + "21SN000183")
if (r.isValid) {
    val expiry = (r["17"]?.value as Gs1Value.Date).date   // 2028-05-31
    val serial = r["21"]?.raw                              // SN000183
} else {
    r.errors.forEach { println("${it.position}: ${it.message}") }
}
```

When an item has several barcodes, parse them together. You get one result per scan:

```kotlin
val label = Gs1.parseItem(listOf("(00)106141410000000019", "(02)10614141000453(37)48"))
val ok = label.all { it.isValid }                          // true, (37) finds its (00) in the other scan
```

`Gs1.encode` goes the other way, from AI and value pairs to the data for a barcode, with the same checks:

```kotlin
val r = Gs1.encode(listOf("01" to "09506000134352", "10" to "AB(1)", "21" to "SN7"))
r.encoded?.raw             // "010950600013435210AB(1)" + GS + "21SN7"
r.encoded?.bracketed       // "(01)09506000134352(10)AB\\(1)(21)SN7", reads back with Gs1.parse
r.encoded?.humanReadable   // "(01)09506000134352 (10)AB(1) (21)SN7", to print under the barcode
r.errors                   // why encoded is null, if it is
```

The separator GS goes after every element that is not in the predefined-length table, except the last.
Your barcode library adds the FNC1 at the start of the symbol.

`Gtin` has helpers for the numbers in (01) and (02):

```kotlin
Gtin.normalize("9506000134352")              // "09506000134352"; null for a wrong check digit or a store's own number
Gtin.checkDigit("950600013435")              // 2
Gtin.indicator("10614141000453")             // 1, a grouping such as a case
Gtin.isVariableMeasure("90614141000459")     // true, indicator 9: weight or size varies
```

`ParseOptions(today = ...)` fixes the reference date for two-digit years, which keeps tests stable.

## Similar projects

- [gs1/gs1-syntax-engine](https://github.com/gs1/gs1-syntax-engine): GS1's own reference
  implementation in C, with Java (JNI), JavaScript/WASM and Swift bindings. It implements every
  linter and also encodes. Use it if you need complete validation and can ship native code.
  gs1-parse is plain Kotlin and returns typed values instead of strings.
- [PeterBrockfeld/BarcodeParser](https://github.com/PeterBrockfeld/BarcodeParser) (JavaScript),
  [xremix/SwiftGS1Barcode](https://github.com/xremix/SwiftGS1Barcode) (Swift),
  [lamoda/gs1-barcode-parser](https://github.com/lamoda/gs1-barcode-parser) (PHP): parsers with
  hand-written AI tables for other languages.

## Bundled data

`src/main/resources/io/github/akincenk/gs1/gs1-syntax-dictionary.txt` is an unmodified copy of
the GS1 Barcode Syntax Dictionary from
[gs1/gs1-syntax-dictionary](https://github.com/gs1/gs1-syntax-dictionary) at commit `c63d8a1`,
Copyright BWIPP project, Zint project and GS1 AISBL, licensed under the Apache License 2.0
(copy next to the file). The ISO 3166 numeric and package type code lists in `Linters.kt`
are taken from the linters of [gs1/gs1-syntax-engine](https://github.com/gs1/gs1-syntax-engine)
at commit `3d1ed1d`, Copyright GS1 AISBL, Apache License 2.0. GS1 is a registered trademark of
GS1 AISBL; this project is not affiliated with GS1.

## Results

CI health over time (measured on GitHub Actions):

- 2026-12-12: CI downloaded every Gradle dependency from Maven Central on each of the 4 matrix
  jobs. 2 of the last 23 CI runs failed before any test ran because Maven Central answered
  HTTP 429 (Too Many Requests). CI now caches `~/.gradle` (`cache: gradle` in `setup-java`).
  On the same commit, the "Test and build the CLI" step took 219 s summed over the 4 jobs
  without the cache and 76 s with it.

## License

MIT, see [LICENSE](LICENSE). The bundled dictionary keeps its Apache 2.0 license.
