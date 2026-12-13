# keystore/

`dev.keystore` is a **public development key** (password `android`, alias
`androiddebugkey`). It is committed on purpose so that:

- local debug builds and CI builds share one stable signature, and
- the Release workflow can still publish installable, in-place-updatable APKs
  when the private release-key secrets are not configured yet.

It is **not secret** and gives no protection against someone else signing an
APK with it. For real distribution add your own release key as GitHub secrets
(see `docs/OTA_SETUP.md`). Switching from this key to a private key requires
users to uninstall once, because Android only updates apps signed with the same
key.
