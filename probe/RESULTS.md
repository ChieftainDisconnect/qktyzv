# What the E72 actually reported

Probe 1.0.0, run on a Nokia E72-1 (Turkish firmware), 2026-07-30. Installed over
the air from `nokiassh.cobanov.run`, which also confirmed that route works.

## Platform

```
platform:  NokiaE72-1/081.003/sw_platform=S6…
profiles:  MIDP-2.1
config:    CLDC-1.1
locale:    tr-TR
encoding:  ISO-8859-1
commports: USB2,COM1,IR1,USB1,BT1,BT2,BT3,…
```

**MIDP 2.1 over CLDC 1.1, as expected.** The shared SSH core targets exactly
this, so it should compile and run unchanged.

**`locale: tr-TR`.** `"I".toLowerCase()` here is a dotless `ı`, so any protocol
code that case-folds an algorithm name stops matching with no error anywhere.
The hand-rolled ASCII conversion and the Turkish-locale test suite are required,
not precautionary.

**`encoding: ISO-8859-1`.** `new String(byte[])` would mangle a hostname or
password with a Turkish letter in it, so UTF-8 has to be coded by hand.

## Canvas

```
windowed:        320x198
double buffered: true
pointer:         false
repeat:          true
colours:         16777216 (true colour)
```

The screen is 320×240; windowed loses 42 pixels to the title bar and the softkey
row. **Full screen is not yet measured** — see below.

No touchscreen, so navigation is the D-pad and the keyboard. Key repeat is
available, which the terminal wants for held arrows.

## Fonts: the system ones are unusable, again

```
system mono (cols x rows, windowed)
  small : 11x19 -> 29x10
  medium: 12x21 -> 26x9
  large : 14x24 -> 22x8
```

Ten rows. MIDP's font choices cannot produce a terminal, so the bitmap atlas is
mandatory rather than a refinement.

```
bitmap atlas (windowed)
  6x9  -> 53x22
  6x11 -> 53x18
  8x14 -> 40x14
```

**6×9 gives 53×22 windowed**, and the existing atlas already covers it. Full
screen should give 53×26 (240/9). Worth confirming.

## Optional APIs

```
JSR-75  FileConnection: yes
JSR-82  Bluetooth:      yes
JSR-177 security:       yes
RMS:                    yes
```

Two of these change the design rather than just being present.

**JSR-75 means a private key can come from a file.** An Ed25519 key can be read
off the memory card rather than typed into a phone.

**JSR-82 means a Bluetooth transport is possible.** RFCOMM hands back a
`StreamConnection`, and the SSH core takes streams and never learns where they
came from — so a laptop-side bridge over Bluetooth would work with no network at
all. Not needed while Wi-Fi is there, but a cheap fallback worth remembering.

## The measurement I got wrong

The first run reported:

```
heap total: 128 KB
free:         4 KB
```

On a phone with 128 MB of RAM. That reads like a catastrophe and means nothing
of the kind: CLDC's `Runtime` has `totalMemory` and `freeMemory` and **no
`maxMemory`**, the S60 heap grows on demand, and `totalMemory` therefore reports
what has been handed out so far — not a budget.

Which means the probe measured something real and labelled it in a way that
invites the wrong conclusion. Fixed in 1.0.1: the lines now say "heap grown to"
and "free in it", and there is a **Heap test** command that answers the actual
question by holding 64 KB blocks until `OutOfMemoryError`, capped at 32 MB so a
generous device does not spend a minute proving it.

A number is not a measurement until you know what it is a number *of*.

## Still to run

Probe 1.0.1 adds the first two:

- [ ] **Heap test** — the real ceiling. Decides the scrollback budget and
      whether the font atlas can be held in memory.
- [ ] **Full screen** toggle, then read the canvas line — confirms 53×26.
- [ ] **Socket test** — and the interesting part is not whether it connects but
      what the phone asks first. An unsigned MIDlet gets a permission prompt;
      if that can be set to once per session the design is unaffected, and if it
      fires on every connection the client has to be built around it.
- [ ] **Keys** — every key, its raw code, and what `getGameAction` claims. This
      screen is the keyboard mapping.
