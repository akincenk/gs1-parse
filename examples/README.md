# Examples

`receiving-dock-scans.txt` is a made-up scan log from a receiving dock: two pallet SSCCs,
case labels with batch, best-before date and catch weight, a GS1 DataMatrix, a GS1 QR code,
and some typical bad scans (damaged check digit, 31 February, a plain Code 128 label, a scanner
that sends `^` instead of GS, a scanner that dropped the separator after a batch number, a GS1 DataMatrix
where the separator after the serial number was lost).
All GTINs and SSCCs use the GS1 example company prefixes 0614141 and 9506000.

The GS separators in the file are real ASCII 29 characters. `cat -v` shows them as `^]`.

The case label with content (02) and count (37) is reported as invalid: in the GS1 rules (02) needs
(37), and (37) needs the pallet's SSCC (00). On a real label the SSCC is a separate barcode.
Each line is checked on its own, so use `--no-associations` for a log like this one, or `--item`
when the log has a blank line between items.

`pallet-labels.txt` is a made-up log of four pallets with a blank line between them, for `--item`.
The first two are correct: SSCC in one barcode, content, count and batch in another. The third has no
barcode with the SSCC, and the batch number on the two sides of the fourth is not the same.

`outbound-labels.txt` is a made-up set of 18 outbound labels in bracketed form, written to hit
the less common checks: a pallet with ship-to address and GEO position, chilled and frozen
pallets with temperatures, a sofa shipped in two boxes, production time, package type, an
invoice with an IBAN (the usual documentation example), a GMN, a roll of labels with its winding
direction and an importer index. Nine labels have one planted mistake each: a `+` sign on a
temperature, piece 3 of 2, hour 25, package type `PLT`, an IBAN with one digit changed, a wrong
check pair, winding direction 5, a `!` importer index and a broken `%` sequence. All nine are
reported and the other nine labels are valid.

`digital-link-scans.txt` is a made-up log of 15 scans of QR and Data Matrix codes that hold a GS1
Digital Link, as a shop's goods-in desk would see them. The first seven are correct: batch and expiry,
catch weight on a shop's own domain, a serial number, a pallet with its content, an encoded `/` in a
batch number, a dock door and a forklift. The other eight have one problem each: serial before batch,
batch after the `?`, a 13-digit GTIN, a wrong check digit, 31 February, a recipe page without any key,
a `/` at the end, and a parameter `236`, which is no AI.

`shop-shelf-scans.txt` is a made-up log of 9 shop barcodes from a scanner that sends symbology
identifiers: an EAN-13, a UPC-A, an EAN-8, the ITF-14 of a case and of a variable measure case. The last
four are refused: a price label from a deli scale, two digits swapped, a UPC-A without its
leading zero, and a coupon.

```sh
gs1-parse < examples/shop-shelf-scans.txt
gs1-parse --today 2027-01-01 < examples/digital-link-scans.txt
gs1-parse --today 2026-11-21 < examples/receiving-dock-scans.txt
gs1-parse --json --today 2026-11-21 < examples/receiving-dock-scans.txt
gs1-parse --no-associations --today 2026-11-21 < examples/receiving-dock-scans.txt
gs1-parse --item --today 2026-12-28 < examples/pallet-labels.txt
gs1-parse --today 2026-12-21 < examples/outbound-labels.txt
```
