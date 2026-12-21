# Prosona

Copyright © the Prosona contributors. Prosona was called Dinle up to version 1.5.3.

Source code: https://github.com/order-afk/Prosona

Prosona is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

Prosona is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details: https://www.gnu.org/licenses/gpl-3.0.html

Prosona works offline. It has no network permission, no analytics and no accounts.

# Libraries

Native code, vendored as AARs in app/libs/:

- sherpa-onnx 2.0.3 (k2-fsa): Apache License 2.0. AAR: https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-2.0.3.aar (SHA-256 4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50). Source: https://github.com/k2-fsa/sherpa-onnx/tree/v2.0.3
- ONNX Runtime 1.28.2 (Microsoft), bundled inside the sherpa-onnx AAR: MIT License. Source: https://github.com/microsoft/onnxruntime
- piper-phonemize 1.6.1 (csukuangfj fork of rhasspy/piper-phonemize): GNU GPL version 3. AAR: https://jitpack.io/com/github/csukuangfj/piper-phonemize/piper-phonemize/v1.6.1/piper-phonemize-v1.6.1.aar (SHA-256 e8cf1b31c85a199f3258144bc5c4c23b1ce942c3e5ed7fea7dd0d4227980e285). Source: https://github.com/csukuangfj/piper-phonemize/tree/v1.6.1
- espeak-ng, statically linked into piper-phonemize: GNU GPL version 3 or later. Source used by the AAR build: https://github.com/csukuangfj/espeak-ng/archive/ed530aa113046142eb5115cf2fc9157854d0ffe1.zip (commit ed530aa113046142eb5115cf2fc9157854d0ffe1)

Java and Kotlin libraries, from Maven:

- AndroidX (Core, Activity, Lifecycle, Room, DataStore), Jetpack Compose and Material 3: Apache License 2.0
- AndroidX Media3 (session, common): Apache License 2.0
- Guava (Google), used by Media3: Apache License 2.0
- Kotlin standard library and kotlinx.coroutines (JetBrains): Apache License 2.0
- jsoup (Jonathan Hedley): MIT License
- Apache Commons Compress: Apache License 2.0
- PDFBox-Android (Tom Roush, a port of Apache PDFBox), used for PDF text extraction: Apache License 2.0
- Bouncy Castle (Legion of the Bouncy Castle), cryptography used by PDFBox-Android for encrypted PDFs: MIT License (Bouncy Castle Licence)
- Material Icons (Google), a subset redrawn as Android vector drawables: Apache License 2.0

# Voices

Voice models are not part of the app and are not covered by its GPL license. You download and import them yourself, and each is governed by its own license, which the app shows when it is imported. You are responsible for following the license of every voice you use.

## Quality: Supertonic 3

The Supertonic 3 weights (Supertone Inc.) are licensed under the BigScience OpenRAIL-M license. Its use restrictions travel with the model and apply to you:

- Do not use generated speech to impersonate a real person or to deceive anyone about who is speaking.
- Disclose that speech is machine-generated where it is shared or published.
- Use it only lawfully, and not for any use the license's Attachment A restricts.

The Supertonic sample code is MIT-licensed. The model used is the sherpa-onnx repackaging (supertonic-3-tts-int8).

## Eco: Piper voices

Each Piper voice is trained on its own dataset, and the dataset's license applies to that voice. Read the voice's MODEL_CARD before you use or share its output.

- tr_TR-fettah-medium: dataset CC0 1.0 (public domain). The default Turkish Eco voice.
- tr_TR-dfki-medium: dataset CC BY-NC-SA 4.0, non-commercial use only.
- Other voices, English ones included: see the MODEL_CARD inside the voice package.

# Fonts

## Literata 3.103

Copyright 2017 The Literata Project Authors (https://github.com/googlefonts/literata)

This Font Software is licensed under the SIL Open Font License, Version 1.1. The license is copied below, and is also available with a FAQ at: http://scripts.sil.org/OFL

Prosona bundles a Modified Version of the Literata static fonts (Regular, Italic, SemiBold, SemiBold Italic) from Google Fonts, taken from the npm package @expo-google-fonts/literata 0.4.3. The changes: the fonts are subset with scripts/subset_fonts.py to Latin (Turkish, Romanian and Vietnamese included), modern Cyrillic and common punctuation, hinting is removed, and the non-breaking hyphen (U+2011) and narrow no-break space (U+202F) are mapped to the font's existing hyphen and thin-space glyphs. Literata has no Reserved Font Name.

SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007

PREAMBLE

The goals of the Open Font License (OFL) are to stimulate worldwide development of collaborative font projects, to support the font creation efforts of academic and linguistic communities, and to provide a free and open framework in which fonts may be shared and improved in partnership with others.

The OFL allows the licensed fonts to be used, studied, modified and redistributed freely as long as they are not sold by themselves. The fonts, including any derivative works, can be bundled, embedded, redistributed and/or sold with any software provided that any reserved names are not used by derivative works. The fonts and derivatives, however, cannot be released under any other type of license. The requirement for fonts to remain under this license does not apply to any document created using the fonts or their derivatives.

DEFINITIONS

"Font Software" refers to the set of files released by the Copyright Holder(s) under this license and clearly marked as such. This may include source files, build scripts and documentation.

"Reserved Font Name" refers to any names specified as such after the copyright statement(s).

"Original Version" refers to the collection of Font Software components as distributed by the Copyright Holder(s).

"Modified Version" refers to any derivative made by adding to, deleting, or substituting -- in part or in whole -- any of the components of the Original Version, by changing formats or by porting the Font Software to a new environment.

"Author" refers to any designer, engineer, programmer, technical writer or other person who contributed to the Font Software.

PERMISSION & CONDITIONS

Permission is hereby granted, free of charge, to any person obtaining a copy of the Font Software, to use, study, copy, merge, embed, modify, redistribute, and sell modified and unmodified copies of the Font Software, subject to the following conditions:

1) Neither the Font Software nor any of its individual components, in Original or Modified Versions, may be sold by itself.

2) Original or Modified Versions of the Font Software may be bundled, redistributed and/or sold with any software, provided that each copy contains the above copyright notice and this license. These can be included either as stand-alone text files, human-readable headers or in the appropriate machine-readable metadata fields within text or binary files as long as those fields can be easily viewed by the user.

3) No Modified Version of the Font Software may use the Reserved Font Name(s) unless explicit written permission is granted by the corresponding Copyright Holder. This restriction only applies to the primary font name as presented to the users.

4) The name(s) of the Copyright Holder(s) or the Author(s) of the Font Software shall not be used to promote, endorse or advertise any Modified Version, except to acknowledge the contribution(s) of the Copyright Holder(s) and the Author(s) or with their explicit written permission.

5) The Font Software, modified or unmodified, in part or in whole, must be distributed entirely under this license, and must not be distributed under any other license. The requirement for fonts to remain under this license does not apply to any document created using the Font Software.

TERMINATION

This license becomes null and void if any of the above conditions are not met.

DISCLAIMER

THE FONT SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO ANY WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF COPYRIGHT, PATENT, TRADEMARK, OR OTHER RIGHT. IN NO EVENT SHALL THE COPYRIGHT HOLDER BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, INCLUDING ANY GENERAL, SPECIAL, INDIRECT, INCIDENTAL, OR CONSEQUENTIAL DAMAGES, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF THE USE OR INABILITY TO USE THE FONT SOFTWARE OR FROM OTHER DEALINGS IN THE FONT SOFTWARE.

## Fonts added in version 1.4

The reader offers thirteen more font families. Each bundled one is licensed under the SIL Open Font License, Version 1.1; the full text is copied once, under Literata above, and is also available with a FAQ at: http://scripts.sil.org/OFL

A font with a Reserved Font Name is bundled byte for byte as released upstream, because the license does not allow a Modified Version to use that name. A font without one is bundled as a Modified Version: where the source is a variable font, static Regular (400) and Bold (700) instances are made with fontTools, then every file is subset with scripts/subset_fonts.py to Basic Latin, Latin-1, Latin Extended-A, Romanian Ș ș Ț ț, general punctuation, currency signs, ™ and −, keeping the kern, liga, clig, calt, locl, mark and mkmk layout features and dropping the DSIG table.

## Merriweather 2.200

Copyright 2020 The Merriweather Project Authors (https://github.com/EbenSorkin/Merriweather4) with Reserved Font Name "Merriweather".

License: SIL Open Font License 1.1.

Bundled unmodified from github.com/SorkinType/Merriweather, fonts/ttf/ (Regular, Italic, Bold, Bold Italic).

## Source Serif 4, version 4.004

Copyright 2014 The Source Serif 4 Project Authors (https://github.com/adobe-fonts/source-serif)

License: SIL Open Font License 1.1. No Reserved Font Name.

Modified Version: Regular, Italic, Bold and Bold Italic, instanced at opsz 20 from the Google Fonts variable fonts (ofl/sourceserif4), then subset as described above.

## Lora 3.008

Copyright 2011 The Lora Project Authors (https://github.com/cyrealtype/Lora-Cyrillic), with Reserved Font Name "Lora".

License: SIL Open Font License 1.1.

Bundled unmodified from Google Fonts (ofl/lora): the upright and italic variable fonts. Weights are picked at runtime on the font's wght axis; the files are not changed.

## Roboto

Roboto is the Android system font. Prosona uses the copy on the phone and bundles nothing.

## Source Sans 3, version 3.052

Copyright 2010-2020 Adobe (http://www.adobe.com/), with Reserved Font Name 'Source'. All Rights Reserved. Source is a trademark of Adobe in the United States and/or other countries.

License: SIL Open Font License 1.1.

Bundled unmodified from Google Fonts (ofl/sourcesans3): the upright and italic variable fonts.

## PT Sans 2.003

Copyright (c) 2010, ParaType Ltd. (http://www.paratype.com/public), with Reserved Font Names "PT Sans" and "ParaType".

License: SIL Open Font License 1.1.

Bundled unmodified from Google Fonts (ofl/ptsans): the ParaType web build, Regular, Italic, Bold and Bold Italic.

## Noto Sans 2.015

Copyright 2022 The Noto Project Authors (https://github.com/notofonts/latin-greek-cyrillic)

License: SIL Open Font License 1.1. No Reserved Font Name.

Modified Version: Regular, Italic, Bold and Bold Italic, instanced at wdth 100 from the Google Fonts variable fonts (ofl/notosans), then subset as described above.

## Atkinson Hyperlegible Next 2.001

Copyright 2020-2024 The Atkinson Hyperlegible Next Project Authors (https://github.com/googlefonts/atkinson-hyperlegible-next)

License: SIL Open Font License 1.1. No Reserved Font Name.

Modified Version: Regular, Italic, Bold and Bold Italic, instanced from the Google Fonts variable fonts (ofl/atkinsonhyperlegiblenext), then subset as described above. Prosona ships Next rather than the original Atkinson Hyperlegible, which has no İ.

## OpenDyslexic 0.990

Copyright (c) 2019-07-29, Abbie Gonzalez (https://abbiecod.es|support@abbiecod.es), with Reserved Font Name OpenDyslexic.

Copyright (c) 12/2012 - 2019

License: SIL Open Font License 1.1.

Bundled unmodified from github.com/antijingoist/opendyslexic, compiled/ (Regular, Italic, Bold and Bold Italic OTF).

## Roboto Mono 3.001

Copyright 2015 The Roboto Mono Project Authors (https://github.com/googlefonts/robotomono)

License: SIL Open Font License 1.1. No Reserved Font Name.

Modified Version: Regular, Italic, Bold and Bold Italic, instanced from the Google Fonts variable fonts (ofl/robotomono), then subset as described above.

## Source Code Pro 1.026

Copyright 2010, 2012 Adobe Systems Incorporated (http://www.adobe.com/), with Reserved Font Name 'Source'. All Rights Reserved. Source is a trademark of Adobe Systems Incorporated in the United States and/or other countries.

License: SIL Open Font License 1.1.

Bundled unmodified from Google Fonts (ofl/sourcecodepro): the upright and italic variable fonts.

## Alice 2.003

Copyright 2011 The Alice Project Authors (https://github.com/cyrealtype/Alice)

License: SIL Open Font License 1.1. No Reserved Font Name.

Modified Version: the static Regular from Google Fonts (ofl/alice), subset as described above. Alice has no Ğ, ğ, İ, Ş or ş; Android draws those letters from a fallback font.

## Comfortaa 3.105

Copyright 2011 The Comfortaa Project Authors (https://github.com/alexeiva/comfortaa), with Reserved Font Name "Comfortaa".

License: SIL Open Font License 1.1.

Bundled unmodified from Google Fonts (ofl/comfortaa): the variable font (wght 300 to 700). It has no italic; Android slants the upright for italic text.
