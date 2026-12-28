/* Reads "linter<TAB>data" lines, prints "linter<TAB>data<TAB>OK|<error name>". */
#include <stdio.h>
#include <string.h>
#include "gs1syntaxdictionary.h"
typedef gs1_lint_err_t (*fn)(const char*, size_t, size_t*, size_t*);
static const struct { const char *name; fn f; } L[] = {
#define X(n) { #n, gs1_lint_##n },
X(pcenc) X(hyphen) X(pieceoftotal) X(csumalpha) X(latitude) X(longitude) X(iban) X(mediatype)
X(packagetype) X(importeridx) X(posinseqslash) X(nozeroprefix) X(hasnondigit) X(couponcode)
X(couponposoffer) X(winding) X(iso5218) X(hh) X(mi) X(ss) X(iso3166alpha2) X(iso3166) X(iso3166999)
};
int main(void) {
  char line[4096];
  while (fgets(line, sizeof line, stdin)) {
    line[strcspn(line, "\n")] = 0;
    char *tab = strchr(line, '\t'); if (!tab) continue; *tab = 0; const char *d = tab + 1;
    size_t i, p = 0, l = 0;
    for (i = 0; i < sizeof L / sizeof L[0]; i++) if (!strcmp(L[i].name, line)) break;
    if (i == sizeof L / sizeof L[0]) { fprintf(stderr, "unknown %s\n", line); return 2; }
    gs1_lint_err_t e = L[i].f(d, strlen(d), &p, &l);
    printf("%s\t%s\t%s\n", line, d, e == GS1_LINTER_OK ? "OK" : gs1_lint_err_str[e]);
  }
  return 0;
}
