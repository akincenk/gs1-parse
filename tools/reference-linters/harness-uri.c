/* Reads one GS1 Digital Link URI per line, prints "uri<TAB>OK|<error text><TAB>element string, ^ for FNC1". */
#include <stdio.h>
#include <string.h>
#include "gs1encoders.h"
int main(void) {
  char line[8192];
  gs1_encoder *ctx = gs1_encoder_init(NULL);
  if (!ctx) return 2;
  while (fgets(line, sizeof line, stdin)) {
    line[strcspn(line, "\n")] = 0;
    if (gs1_encoder_setDataStr(ctx, line)) printf("%s\tOK\t%s\n", line, gs1_encoder_getAIdataStr(ctx));
    else printf("%s\t%s\t\n", line, gs1_encoder_getErrMsg(ctx));
  }
  gs1_encoder_free(ctx);
  return 0;
}
