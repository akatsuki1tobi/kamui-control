# Add your remote / Adicione seu controle

Remotes in this folder go into the app. The format is the same as Flipper-IRDB, so they can also be offered there.

1. **Capture the buttons.** Use a Flipper Zero, or an infrared receiver with an Arduino/ESP board and a library such as IRremoteESP8266. Phones with an infrared blaster can normally only send, not receive.
2. **Save one `.ir` file** at `remotes/<Category>/<Brand>/<Model>.ir`, for example `remotes/TVs/Philco/PTV32G50.ir`. Use plain letters, without accents.
3. **Write a comment** with the device model, the country where it is sold and whether you tested the file.
4. **Check it:** `python -I tools/check_remote.py`
5. **Open a pull request.** If you do not use git, open an issue and paste the file there.

```
Filetype: IR signals file
Version: 1
# Brand and model, country, "tested on the real device" or "not tested"
name: Power
type: parsed
protocol: NEC
address: 04 00 00 00
command: 08 00 00 00
```

Only send signals you captured yourself or that are already in the public domain, and no personal data.
By sending a remote you release it under [CC0](../LICENSES/CC0-1.0.txt), so any project can use it.

`wanted.txt` lists the brands we are looking for. `python -I tools/coverage.py` shows which ones are still missing.

---

**Em português:** capture os botões com um Flipper Zero ou um receptor de infravermelho ligado a um Arduino/ESP
(o celular normalmente só envia, não recebe). Salve como no exemplo acima, confira com `check_remote.py` e mande um
pull request. Se não usa git, abra uma issue e cole o arquivo. Mande só sinais que você mesmo capturou ou que já são
de domínio público: eles ficam livres para qualquer projeto usar (CC0).
