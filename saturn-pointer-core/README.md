# Ymir Pointer: Saturn core for RetroArch (Android)

[Brimir](https://github.com/coredds/brimir) 0.16.0 (GPL-3.0, built on Ymir) plus a pointer search.
`pointer-search.patch` is the whole change; the workflow applies it to that exact version and builds the core.

Type commands as a cheat's code (Handler: Emulator), then Apply Changes:

- `FIND8`, `FIND16` or `FIND32` + address: the address RetroArch's cheat search found, at that size.
  After the value moves, use it again with the new address to narrow the results.
- `NEW16` + address: start over.
- `LOCK 99`: hold the value at 99 through the best result. `LOCK 99 2` uses the second one.

LOCK also saves the best 20 results as "<game> (pointers).cht" in RetroArch's save folder.
