# KAMUI Control

Free Android universal remote for phones with an infrared blaster, with an open database of remotes that aims to
cover the brands other databases miss. No ads, no account, no tracking, works offline.

It started in Brazil and the app is still only in Brazilian Portuguese. English and Spanish are next: see the
[roadmap](ROADMAP.md).

[Português](#português)

## What it does

- **1,997 remotes** in 21 kinds of device, stored on the phone.
- **Finds the right code for you:** asks whether the device is on, then tries the most common code of the brand first.
- **Air conditioners:** 17 signal types, ported from IRremoteESP8266, that send the whole setting at once (mode, temperature, fan, vane
  and extras such as turbo and sleep).
- **Shortcuts, routines and sleep timer,** home-screen widget, notification remote and quick-settings tile.
- **Voice commands in Portuguese,** through the phone's own speech recognizer.
- **Samsung, LG and Roku TVs over the home Wi-Fi,** without pointing the phone.

## What has been tested

Please read this before trusting it with your device:

- Infrared: one Android 13 phone controlling one LG TV.
- Air conditioners: checked on a PC against values from IRremoteESP8266's captures and tests (some types only in part), **not** yet on a real unit.
- Wi-Fi TVs: checked against simulated TVs on a PC, **not** yet on a real one.

Reports from other phones and devices are the most useful contribution. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Help cover more of the world

Many brands sold in Latin America, India, Africa and Southeast Asia have no recorded code in the public-domain
folders this app is built from, including Brazilian ones such as Philco, Semp and Multilaser. You can [add a remote](remotes/README.md), report a test or ask
for a missing brand. `python -I tools/coverage.py` shows what is missing.

## Build

JDK 17 and the Android SDK (platform 35) are needed.

```
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

To rebuild the code base from a copy of Flipper-IRDB:

```
python -I tools/build_irdb.py <Flipper-IRDB folder> app/src/main/assets
```

## Useful parts for other projects

- `Ac.java`: the air-conditioner encoders in plain Java, with no Android dependency.
- `Ir.java`: Flipper-style codes (NEC, Samsung32, RC5, RC6, SIRC, Kaseikyo, RCA, Pioneer) to the pattern used by `ConsumerIrManager`.
- `tools/build_irdb.py`: packs `.ir` files into two small files for offline use.

## Made with Claude Code

The code in this repository is written with Claude Code, under human direction.

## Licence

MIT, except the parts listed in [NOTICE.md](NOTICE.md) (the air-conditioner encoders are LGPL-2.1, the codes are CC0).

---

## Português

Controle universal grátis para celular Android com infravermelho, com uma base aberta que quer cobrir as marcas que faltam nas outras.
Sem anúncio, sem conta, sem rastreio e funciona sem internet.

- **1.997 controles** de 21 tipos de aparelho, guardados no celular.
- **Acha o código para você:** pergunta se o aparelho está ligado e testa primeiro o código mais comum da marca.
- **Ar-condicionado** com 17 tipos de sinal, **atalhos, rotinas, timer, widget** e **comando de voz em português.**
- **TVs Samsung, LG e Roku pelo Wi-Fi de casa,** sem apontar o celular.

**O que falta:** a base livre ainda não tem controle de marcas comuns aqui, como Philco, Semp e Multilaser. Se você
consegue capturar os sinais, veja [como adicionar seu controle](remotes/README.md). O plano está no [ROADMAP.md](ROADMAP.md).

**O que já foi testado:** infravermelho em um celular com Android 13 e uma TV LG. O ar-condicionado e as TVs pelo Wi-Fi
só foram conferidos no computador. Se testar no seu aparelho, conte como foi: é a ajuda que mais faz falta.
