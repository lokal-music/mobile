#ifndef LOKAL_MOBILE_CORE_H
#define LOKAL_MOBILE_CORE_H

#include <stdint.h>
#include <stdbool.h>

#ifdef __cplusplus
extern "C" {
#endif

/**
 * Initialize the shared Lokal Native core with a writable SQLite database path.
 * Returns a newly allocated UTF-8 JSON string (caller MUST free with lokal_core_free_string).
 */
char *lokal_core_init(const char *db_path_utf8);

/**
 * Dispatch a UTF-8 JSON command/query to the initialized core.
 * Request format: { "op": "<operation>", "payload": { ... } }
 * Response format: { "ok": true, "data": ... } or { "ok": false, "error": "..." }
 * Returns a newly allocated UTF-8 JSON string (caller MUST free with lokal_core_free_string).
 */
char *lokal_core_dispatch(const char *json_cmd_utf8);

/**
 * Return the semantic version of lokal-mobile-core as a newly allocated UTF-8 string.
 * Caller MUST free with lokal_core_free_string.
 */
char *lokal_core_version(void);

/**
 * Free a string returned by lokal_core_init, lokal_core_dispatch, or lokal_core_version.
 * Safe to call with NULL.
 */
void lokal_core_free_string(char *ptr);

#ifdef __cplusplus
}
#endif

#endif /* LOKAL_MOBILE_CORE_H */
