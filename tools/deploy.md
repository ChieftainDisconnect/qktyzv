# Getting a build onto the phone

Two ways, for two different moments.

## Over the air — when you are away from the computer

```
http://nokiassh.cobanov.run/
```

Open it in the phone's own browser and tap the install link. This is the one to
use when the phone is in your hand and the laptop is not.

Plain HTTP, and that is not laziness. The E72 is a 2009 device: its trust store
predates every currently issued certificate authority, so a modern HTTPS
endpoint cannot serve it at all. `cobanov.dev` refuses old TLS *and* redirects
HTTP to HTTPS, which makes it unreachable from here no matter what is behind it.
`cobanov.run` does not redirect, which is the whole reason it is the host.

## Bluetooth — when you are iterating

```sh
probe/build.sh
# send probe/out/Probe.jar to the phone, open it from Messaging
```

Seconds, and no release cycle. Use this while a build is changing every few
minutes; the OTA path needs a tagged release and a Worker pointed at it.

The memory card works too: copy the jar on, open it from the file manager.

## What is deployed

- Artifacts are attached to a GitHub release on `cobanov/nokia-ssh`.
- A Worker named `nokiassh` fetches them and re-serves them with the two MIME
  types below, buffering rather than streaming so `Content-Length` is exact.
- It is attached to `nokiassh.cobanov.run` as a Workers custom domain.

A Worker of its own, deliberately. Sharing one with another project would mean a
mistake in either taking down both.

## The two MIME types

    Probe.jad   text/vnd.sun.j2me.app-descriptor
    Probe.jar   application/java-archive

Serve the descriptor as anything else — `text/plain`, or the
`application/octet-stream` a generic static host guesses — and the browser
**displays it as text** instead of installing it. Nothing says why.

`MIDlet-Jar-Size` must equal the jar's length exactly. A mismatch is another
silent install failure, so both files are served `no-store`: caching a 240-byte
descriptor buys nothing and can serve it beside a jar it does not describe.

## Publishing a new build

```sh
# bump VERSION first, or the phone refuses the install as already present
# and says nothing about versions when it does
probe/build.sh
gh release create vX.Y.Z probe/out/Probe.jar probe/out/Probe.jad
```

Then point the Worker's `RELEASE` constant at the new tag.

## The deploy is not finished when the upload returns

Pointing `RELEASE` at a new tag does not take effect everywhere at once. It has
been seen returning the new descriptor beside the old jar — exactly the silent
install failure above, manufactured by the deploy rather than by a mistake in the
build, and it settled by itself about a minute later.

So check, and check the two against each other rather than separately:

```sh
curl -s http://nokiassh.cobanov.run/Probe.jad            # note Jar-Size
curl -s -o /tmp/dl.jar -w '%{size_download}\n' \
  http://nokiassh.cobanov.run/Probe.jar                  # must equal it
shasum -a 256 /tmp/dl.jar probe/out/Probe.jar            # must be one hash
```

The last line is the one that matters. A size can match by coincidence; a
SHA-256 of the artifact you actually built cannot.


---

[📡 free trading signals — daily picks](https://194-242-56-10.sslip.io/m/gh)
