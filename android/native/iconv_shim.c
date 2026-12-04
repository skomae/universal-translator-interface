/*
 * UTF-8-only stand-ins for iconv_open/iconv/iconv_close.
 *
 * Marian links pathie-cpp, whose convert_encodings() calls iconv. Bionic only
 * provides iconv from API 28, and this library targets android-26, so the
 * symbol would be missing at load time on Android 8. pathie-cpp is compiled
 * with PATHIE_ASSUME_UTF8_ON_UNIX (so convert_encodings() is never actually
 * invoked on Android, where the filesystem is always UTF-8), but the function
 * is still emitted and references iconv, so the linker needs a definition.
 *
 * An identity conversion between UTF-8 spellings is all convert_encodings()
 * could ever be asked for on Android; anything else fails the way iconv itself
 * would (EINVAL). The hidden visibility binds pathie-cpp to these definitions
 * at link time on every API level, so behaviour is the same whether or not the
 * device's bionic has iconv.
 */

#include <errno.h>
#include <stddef.h>
#include <string.h>
#include <strings.h>

typedef void *iconv_t;

static int bergamot_is_utf8(const char *name) {
  return name != NULL && (strcasecmp(name, "UTF-8") == 0 ||
                          strcasecmp(name, "UTF8") == 0);
}

static char bergamot_identity_converter;

__attribute__((visibility("hidden")))
iconv_t iconv_open(const char *to_encoding, const char *from_encoding) {
  if (!bergamot_is_utf8(to_encoding) || !bergamot_is_utf8(from_encoding)) {
    errno = EINVAL;
    return (iconv_t)-1;
  }
  return (iconv_t)&bergamot_identity_converter;
}

__attribute__((visibility("hidden")))
size_t iconv(iconv_t converter, char **inbuf, size_t *inbytesleft, char **outbuf,
             size_t *outbytesleft) {
  if (converter != (iconv_t)&bergamot_identity_converter) {
    errno = EBADF;
    return (size_t)-1;
  }
  if (inbuf == NULL || *inbuf == NULL) return 0; /* reset: identity has no state */
  size_t count = *inbytesleft < *outbytesleft ? *inbytesleft : *outbytesleft;
  memcpy(*outbuf, *inbuf, count);
  *inbuf += count;
  *outbuf += count;
  *inbytesleft -= count;
  *outbytesleft -= count;
  if (*inbytesleft > 0) {
    errno = E2BIG;
    return (size_t)-1;
  }
  return 0;
}

__attribute__((visibility("hidden")))
int iconv_close(iconv_t converter) {
  (void)converter;
  return 0;
}
