# Third-party material

KAMUI Control itself is under the MIT License (`LICENSE`), except for the parts below.

| Part | Where | Licence |
|---|---|---|
| Air-conditioner encoders, ported to Java from [IRremoteESP8266](https://github.com/crankyoldgit/IRremoteESP8266) (David Conran and contributors) | `app/src/main/java/com/kamui/control/Ac.java`, `app/src/test/.../AcVectors*.java` | LGPL-2.1, `LICENSES/LGPL-2.1.txt` |
| Infrared codes from [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB), category folders only | `app/src/main/assets/kc_*` | CC0-1.0, `LICENSES/CC0-1.0.txt` |
| Remotes sent by contributors | `remotes/`, and `app/src/main/assets/kc_*` when built in | CC0-1.0 |
| LG webOS pairing handshake, from [PyWebOSTV](https://github.com/supersaiyanmode/PyWebOSTV) | `app/src/main/java/com/kamui/control/Wifi.java` | MIT, Copyright (c) 2017 Srivatsan Iyer (same text as `LICENSE`) |
| [Gradle](https://gradle.org) wrapper, used only to build | `gradlew`, `gradlew.bat`, `gradle/wrapper/` | Apache-2.0, `LICENSES/Apache-2.0.txt` |

`tools/build_irdb.py` can also read Flipper-IRDB's `_Converted_` folder and the LIRC remotes. They are **not**
included here: their original licences are different or not stated. Use them only for your own build.

Brand names are used only to say which device a remote works with. This project is not affiliated with any of them.
