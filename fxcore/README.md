# fxcore

A tiny runner for the Firefox VPN core. The GitHub workflow copies `main.go` and
`extra-roots.pem` into the upstream core's `core/cmd/fxcore/` folder (the core keeps
its packages under `internal/`) and builds it for Android as `libfxcore.so`.

The app starts it like the other cores:

```
libfxcore.so -data-dir <files>/firefox -listen 127.0.0.1:1819 -country fastest -transport h2
```

It prints `FXCORE_READY <host:port>` when its private API is up. The API is protected by the
token in `<data-dir>/local-api.token` (header `X-Local-Token`). It stops on SIGTERM or when
its standard input closes.
