# Notices

Sidetrack is free software under the **GNU General Public License, version 3 only**
(`GPL-3.0-only`). The full text is [`LICENSE`](LICENSE). There is no warranty, to the extent
permitted by law.

`GPL-3.0-only` means version 3 and no later version: `:provider-youtubemusic` links InnerTubeX,
which does not offer the "or later" option, so Sidetrack cannot either.

This file exists because the licence changed. Sidetrack shipped under the MIT licence up to and
including 0.4.6, and MIT is one-way compatible with the GPL: the permissive grants below stay in
force for the code that was published under them, and the current tree is additionally available
under the GPL. Nothing here withdraws a right MIT already granted.

## Sidetrack

```
Sidetrack — a music player for the Sidephone, built around its keypad.
Copyright (c) 2026 Harlen Postill
Copyright (c) 2026 Manuel Rottschäfer
```

Current releases are `GPL-3.0-only`; see [`LICENSE`](LICENSE). Every release tagged up to and including
0.4.6 is also available under the MIT licence, whose text and grant follow verbatim:

```
MIT License

Copyright (c) 2026 Harlen Postill
Copyright (c) 2026 Manuel Rottschäfer

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Third-party notices

### Sidekit (MIT)

Sidetrack links the Sidekit SDK and the Sidekit design system, built from Harlen Postill's Sidekit
(<https://github.com/HarlenPostill/Sidekit>) and published as
`hrln.interactive.sidekit` from <https://manuel-rtsch.github.io/Sidekit-SDK/maven>. Sidekit is MIT
licensed and stays MIT licensed; its grant is unaffected by Sidetrack's relicensing.

```
MIT License

Copyright (c) 2026 Harlen Postill

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### librespot (MIT)

The Spotify playback engine in `native/sidetrack-spotify` links librespot from the downstream fork
`github.com/manuel-rtsch/librespot`, pinned by commit in `Cargo.toml`; its `sidetrack` branch is
upstream `dev` plus the patches listed in `native/sidetrack-spotify/README.md`. The upstream licence
ships with this tree as `native/sidetrack-spotify/LICENSE-librespot`:

```
The MIT License (MIT)

Copyright (c) 2015 Paul Lietar

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### hyper-proxy2 (MIT)

`native/vendor/hyper-proxy2` carries a vendored dependency bump on top of hyper-proxy2 0.1.0. The
upstream licence ships beside it as `native/sidetrack-spotify/LICENSE-hyper-proxy2`:

```
The MIT License (MIT)

Copyright (c) 2017 Johann Tuffe
Copyright (c) 2024 Natsuki Ikeguchi

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### InnerTubeX and quackjs (GPL-3.0-only)

`:provider-youtubemusic` links [InnerTubeX](https://github.com/MetrolistGroup/innertubex) and its
cipher backend [quackjs](https://github.com/MetrolistGroup/quackjs), both published through JitPack
and both `GPL-3.0-only`. These two dependencies are what make the combined work GPL-3.0-only. Their
source is available at the links above, and the licence text is the same [`LICENSE`](LICENSE) this
repository ships.

### Jellyfin SDK for Kotlin (LGPL-3.0)

`provider-jellyfin` links the Jellyfin Kotlin SDK as a library; its source is never bundled into
Sidetrack's sources. Licence text: <https://www.gnu.org/licenses/lgpl-3.0.txt>.

### AndroidX, Jetpack Compose, Kotlin, KotlinX (Apache 2.0)

Licence text: <https://www.apache.org/licenses/LICENSE-2.0>.
