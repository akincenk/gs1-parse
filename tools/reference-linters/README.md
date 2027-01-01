# Reference linter answers

`src/test/resources/io/github/akincenk/gs1/reference-linters.txt` holds the answers of the GS1
Syntax Engine's own linters for about 7,800 generated values. `LintersTest` checks that
gs1-parse passes and fails exactly the same values. The file is checked in, so the tests need
no C compiler.

To regenerate it, or to compare more values with another seed:

```sh
git clone https://github.com/gs1/gs1-syntax-engine.git /tmp/gs1-syntax-engine
git -C /tmp/gs1-syntax-engine checkout 3d1ed1d
S=/tmp/gs1-syntax-engine/src/c-lib/syntax
cc -O1 -w -DGS1_LINTER_ERR_STR_EN -I$S -o /tmp/gs1-ref harness.c $S/lint_*.c $S/gs1syntaxdictionary.c
python3 gen.py 1 | /tmp/gs1-ref > values.txt
```

Keep the three header lines of the existing file. Seeds 1 to 6 were compared when the linters
were added (about 47,000 values, no difference).

## Digital Link URIs

`reference-uris.txt` in the same folder holds the engine's answers for 2,000 generated GS1 Digital
Link URIs; `DigitalLinkTest` expects the same verdict and the same elements. To regenerate it:

```sh
S=/tmp/gs1-syntax-engine/src/c-lib
cc -O1 -w -DGS1_LINTER_ERR_STR_EN -I$S -I$S/syntax -o /tmp/gs1-ref-uri harness-uri.c \
  $S/{ai,dl,gs1encoders,scandata,syn}.c $S/syntax/lint_*.c $S/syntax/gs1syntaxdictionary.c
D=../../src/main/resources/io/github/akincenk/gs1/gs1-syntax-dictionary.txt
python3 gen_uri.py $D 1 2000 | /tmp/gs1-ref-uri > uris.txt
```

Seeds 11 to 15 with 20,000 URIs each were compared when the feature was added. The only
differences were 17 URIs refused by the engine's company prefix checks, which gs1-parse skips. The
generator leaves out (7007) periods: gs1-parse refuses one that ends before it starts, the engine
accepts it.
