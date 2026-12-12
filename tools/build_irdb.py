"""Builds KAMUI Control's offline code base. / Monta a base de controles do KAMUI Control.

Usage:  python -I build_irdb.py <Flipper-IRDB folder> <assets folder> [--converted] [--lirc <lirc remotes folder>]

Sources:
  * Flipper-IRDB, category folders (CC0). This is what the repository ships.
  * remotes/ in this repository, same layout (CC0): remotes sent by contributors.
  * --converted: Flipper-IRDB/_Converted_ (CSV, IR_Plus, Pronto), remotes converted from other databases.
  * --lirc: lircd.conf files, converted here to raw timings.
The last two (--converted and --lirc) are for personal builds only: their original licences are different or not stated,
so please do not commit a base built with them. See NOTICE.md.

Controles iguais (mesmos sinais) da mesma marca e categoria entram uma vez só.

Gera kc_index.json (categorias > marcas > modelos) e kc_codes.bin (botões de cada modelo,
um bloco deflate por modelo).
"""
import json, os, re, sys, zlib

# categorias do app (estilo Mi Control): nome, ícone
CATEGORIES = [
    ("TV", "tv"), ("Ar-condicionado", "ac"), ("TV box / Streaming", "box"), ("Receptor / TV a cabo", "sat"),
    ("Ventilador", "fan"), ("Projetor", "projector"), ("Som / Soundbar / Caixa", "speaker"),
    ("Receiver / Amplificador", "receiver"), ("DVD / Blu-ray", "dvd"), ("CD / Fita / MP3", "cd"),
    ("Videocassete", "vcr"), ("Luz / LED", "light"), ("Câmera", "camera"), ("Aquecedor / Lareira", "heater"),
    ("Purificador / Umidificador", "purifier"), ("Robô aspirador", "vacuum"), ("Videogame", "console"),
    ("Som automotivo", "car"), ("Chaveador / HDMI", "switch"), ("Computador / Mídia", "pc"), ("Outros", "remote"),
]
KIND = dict(CATEGORIES)

# pastas da Flipper-IRDB -> categoria do app
FOLDERS = {
    "TVs": "TV", "ACs": "Ar-condicionado", "Projectors": "Projetor", "SoundBars": "Som / Soundbar / Caixa",
    "Speakers": "Som / Soundbar / Caixa", "Audio_and_Video_Receivers": "Receiver / Amplificador", "Fans": "Ventilador",
    "LED_Lighting": "Luz / LED", "Streaming_Devices": "TV box / Streaming", "Cable_Boxes": "Receptor / TV a cabo",
    "DVB-T": "Receptor / TV a cabo", "TV_Tuner": "Receptor / TV a cabo", "Converters": "Chaveador / HDMI",
    "Monitors": "TV", "DVD_Players": "DVD / Blu-ray", "Blu-Ray": "DVD / Blu-ray", "CD_Players": "CD / Fita / MP3",
    "VCR": "Videocassete", "Laserdisc": "DVD / Blu-ray", "MiniDisc": "CD / Fita / MP3", "Consoles": "Videogame",
    "Air_Purifiers": "Purificador / Umidificador", "Humidifiers": "Purificador / Umidificador",
    "Heaters": "Aquecedor / Lareira", "Fireplaces": "Aquecedor / Lareira", "Vacuum_Cleaners": "Robô aspirador",
    "Cameras": "Câmera", "CCTV": "Câmera", "Car_Multimedia": "Som automotivo", "Head_Units": "Som automotivo",
    "Multimedia": "Computador / Mídia", "Touchscreen_Displays": "TV", "Digital_Signs": "TV", "Whiteboards": "TV",
    "Videoconferencing": "Câmera", "Picture_Frames": "Outros", "Computers": "Computador / Mídia",
    "KVM": "Chaveador / HDMI", "KVMs": "Chaveador / HDMI", "Clocks": "Outros", "Toys": "Outros",
    "Universal_TV_Remotes": "TV", "Miscellaneous": "Outros", "Bidet": "Outros", "Dust_Collectors": "Outros",
    "Handicap_Ceiling_Lifts": "Outros", "SuperSonic": "Outros", "Window_cleaners": "Outros",
}

# palavras no nome do aparelho -> categoria (a primeira que bater vale)
GUESS = [
    ("Ar-condicionado", r"air ?con|aircon|\bac\b|a/c|climat|split|ar condicionado|\bhvac\b|heat ?pump"),
    ("Projetor", r"projec|projet|beamer|\bproj\b"),
    ("Robô aspirador", r"vacuum|roomba|aspirador"),
    ("Purificador / Umidificador", r"purif|humidif|dehumid"),
    ("Aquecedor / Lareira", r"heater|fireplace|aquecedor|lareira"),
    ("Ventilador", r"\bfans?\b|ventil|ceiling"),
    ("Luz / LED", r"\bled\b|light|lamp|bulb|\brgb\b|dimmer|lighting"),
    ("Videogame", r"xbox|playstation|\bps[2345]\b|nintendo|\bgame"),
    ("Som automotivo", r"\bcar\b|head ?unit|automot"),
    ("Câmera", r"camera|\bcam\b|cctv|camcorder"),
    ("Chaveador / HDMI", r"switch|hdmi|matrix|\bkvm\b|splitter|selector"),
    ("Computador / Mídia", r"\bpc\b|\bmce\b|media ?center|computer|laptop|notebook|tv ?card|\busb\b|soundcard|sound card|htpc|windows|linux|mythtv|xbmc|kodi"),
    ("TV box / Streaming", r"roku|apple ?tv|fire ?tv|chromecast|android|streaming|media ?player|mediaplayer|\bmi ?box\b|tv ?box|netflix"),
    ("Receptor / TV a cabo", r"\bsat\b|satellite|\bdss\b|cable|\bstb\b|set ?top|settop|dvb|decoder|tivo|\bdvr\b|\bpvr\b|iptv|digital ?recorder|receptor|freeview|sky\b|directv|dish"),
    ("DVD / Blu-ray", r"dvd|blu|\bbd\b|\bbdp|laser ?disc|laserdisc"),
    ("Videocassete", r"\bvcr\b|\bvhs\b|video ?cassette|videocassete"),
    ("CD / Fita / MP3", r"\bcd\b|\bcdp|tape|cassette|\bmp3\b|ipod|minidisc|\bmd\b|jukebox|walkman|cd-r|music ?server"),
    ("Som / Soundbar / Caixa", r"soundbar|sound ?bar|speaker|subwoofer|boombox|caixa|karaoke|mini ?system|micro ?system"),
    ("Receiver / Amplificador", r"receiver|\bamp\b|amplif|\bavr\b|tuner|processor|preamp|pre-amp|surround|hi-?fi|stereo|radio|audio"),
    ("TV", r"\btv\b|televis|\blcd\b|plasma|monitor|hdtv|\bled ?tv|display|\bcrt\b|oled|qled"),
]
GUESS = [(c, re.compile(r, re.I)) for c, r in GUESS]


def guess_cat(text, keys):
    t = " " + text.replace("_", " ") + " "
    for c, rx in GUESS:
        if rx.search(t):
            return c
    k = set(keys)
    if {"temp_up", "temp_dn"} & k: return "Ar-condicionado"
    if ("ch_up" in k or "5" in k) and ("input" in k or "vol_up" in k): return "TV"
    if {"eject"} & k or ({"play", "stop"} <= k): return "DVD / Blu-ray"
    if {"swing", "speed"} & k and "vol_up" not in k: return "Ventilador"
    return "Outros"


# nome do botão na base -> (chave padrão, rótulo em português)
KEYS = {
    "power": ("power", "LIGA/DESL"), "pwr": ("power", "LIGA/DESL"), "power_toggle": ("power", "LIGA/DESL"),
    "on_off": ("power", "LIGA/DESL"), "onoff": ("power", "LIGA/DESL"), "standby": ("power", "LIGA/DESL"),
    "on": ("on", "LIGAR"), "power_on": ("on", "LIGAR"), "poweron": ("on", "LIGAR"), "pwr_on": ("on", "LIGAR"),
    "off": ("off", "DESLIGAR"), "power_off": ("off", "DESLIGAR"), "poweroff": ("off", "DESLIGAR"), "pwr_off": ("off", "DESLIGAR"),
    "vol_up": ("vol_up", "VOL +"), "vol+": ("vol_up", "VOL +"), "volume_up": ("vol_up", "VOL +"), "volup": ("vol_up", "VOL +"),
    "vol_dn": ("vol_dn", "VOL −"), "vol-": ("vol_dn", "VOL −"), "vol_down": ("vol_dn", "VOL −"), "volume_down": ("vol_dn", "VOL −"),
    "voldown": ("vol_dn", "VOL −"), "volume_dn": ("vol_dn", "VOL −"),
    "mute": ("mute", "MUDO"),
    "ch_next": ("ch_up", "CANAL +"), "ch_up": ("ch_up", "CANAL +"), "ch+": ("ch_up", "CANAL +"), "channel_up": ("ch_up", "CANAL +"),
    "ch_prev": ("ch_dn", "CANAL −"), "ch_dn": ("ch_dn", "CANAL −"), "ch_down": ("ch_dn", "CANAL −"), "ch-": ("ch_dn", "CANAL −"),
    "channel_down": ("ch_dn", "CANAL −"),
    "up": ("up", "▲"), "down": ("down", "▼"), "left": ("left", "◀"), "right": ("right", "▶"),
    "ok": ("ok", "OK"), "select": ("ok", "OK"), "enter": ("ok", "OK"), "confirm": ("ok", "OK"),
    "menu": ("menu", "MENU"), "back": ("back", "VOLTAR"), "return": ("back", "VOLTAR"),
    "home": ("home", "INÍCIO"), "exit": ("exit", "SAIR"),
    "source": ("input", "ENTRADA"), "input": ("input", "ENTRADA"), "tv/av": ("input", "ENTRADA"), "av": ("input", "ENTRADA"),
    "play": ("play", "PLAY"), "pause": ("pause", "PAUSA"), "play_pause": ("play_pause", "PLAY/PAUSA"),
    "stop": ("stop", "PARAR"), "next": ("next", "PRÓXIMO"), "prev": ("prev", "ANTERIOR"), "previous": ("prev", "ANTERIOR"),
    "rewind": ("rew", "VOLTA RÁPIDO"), "rew": ("rew", "VOLTA RÁPIDO"), "fast_ba": ("rew", "VOLTA RÁPIDO"),
    "forward": ("ff", "AVANÇO RÁPIDO"), "ff": ("ff", "AVANÇO RÁPIDO"), "fast_fo": ("ff", "AVANÇO RÁPIDO"),
    "fast_forward": ("ff", "AVANÇO RÁPIDO"),
    "info": ("info", "INFO"), "display": ("info", "INFO"), "guide": ("guide", "GUIA"), "epg": ("guide", "GUIA"),
    "settings": ("settings", "AJUSTES"), "setup": ("settings", "AJUSTES"),
    "temp+": ("temp_up", "TEMP +"), "temp_up": ("temp_up", "TEMP +"), "temp-": ("temp_dn", "TEMP −"), "temp_dn": ("temp_dn", "TEMP −"),
    "temp_down": ("temp_dn", "TEMP −"),
    "mode": ("mode", "MODO"), "fan": ("fan", "VENTILAÇÃO"), "fan_speed": ("fan", "VENTILAÇÃO"), "speed": ("speed", "VELOCIDADE"),
    "swing": ("swing", "ALETA / GIRAR"), "oscillate": ("swing", "ALETA / GIRAR"), "osc": ("swing", "ALETA / GIRAR"),
    "rotate": ("swing", "ALETA / GIRAR"), "timer": ("timer", "TIMER"), "sleep": ("sleep", "DORMIR"),
    "netflix": ("netflix", "NETFLIX"), "youtube": ("youtube", "YOUTUBE"), "prime": ("prime", "PRIME VIDEO"),
    "red": ("red", "VERMELHO"), "green": ("green", "VERDE"), "yellow": ("yellow", "AMARELO"), "blue": ("blue", "AZUL"),
    "rec": ("rec", "GRAVAR"), "record": ("rec", "GRAVAR"), "eject": ("eject", "EJETAR"), "open/close": ("eject", "EJETAR"),
    "subtitle": ("subtitle", "LEGENDA"), "subtitles": ("subtitle", "LEGENDA"), "audio": ("audio", "ÁUDIO"),
    "zoom": ("zoom", "ZOOM"), "freeze": ("freeze", "CONGELAR"), "bluetooth": ("bluetooth", "BLUETOOTH"),
    "usb": ("usb", "USB"), "aux": ("aux", "AUX"), "tv": ("tv", "TV"), "repeat": ("repeat", "REPETIR"),
    "cc": ("subtitle", "LEGENDA"), "clear": ("clear", "LIMPAR"), "auto": ("auto", "AUTO"), "white": ("white", "BRANCO"),
    "flash": ("flash", "FLASH"), "brightness_up": ("bright_up", "BRILHO +"), "bright+": ("bright_up", "BRILHO +"),
    "brightness_down": ("bright_dn", "BRILHO −"), "bright-": ("bright_dn", "BRILHO −"), "dim": ("bright_dn", "BRILHO −"),
    "light": ("light", "LUZ"), "turbo": ("turbo", "TURBO"), "eco": ("eco", "ECONÔMICO"), "cool": ("cool", "FRIO"),
    "heat": ("heat", "QUENTE"), "dry": ("dry", "DESUMIDIFICAR"), "dh": ("dry", "DESUMIDIFICAR"),
}
KEYS.update({
    "play/pause": ("play_pause", "PLAY/PAUSA"), "fwd": ("ff", "AVANÇO RÁPIDO"), "bright_up": ("bright_up", "BRILHO +"),
    "bright_down": ("bright_dn", "BRILHO −"), "bt": ("bluetooth", "BLUETOOTH"), "skip_back": ("prev", "ANTERIOR"),
    "skip_fwd": ("next", "PRÓXIMO"), "skip_forward": ("next", "PRÓXIMO"),
})
for i in range(10):
    KEYS[str(i)] = (str(i), str(i))

# botões sem lugar fixo no controle: só traduz o nome
LABELS = {
    "aspect": "FORMATO", "music": "MÚSICA", "text": "TEXTO", "txt": "TEXTO", "fade": "ESMAECER", "strobe": "PISCAR",
    "search": "BUSCAR", "list": "LISTA", "fav": "FAVORITOS", "options": "OPÇÕES", "option": "OPÇÕES", "opt": "OPÇÕES",
    "tools": "FERRAMENTAS", "top_menu": "MENU DO DISCO", "sound": "SOM", "plus": "+", "minus": "−", "reset": "REINICIAR",
    "video": "VÍDEO", "reverse": "INVERTER", "smooth": "SUAVE", "ch_list": "LISTA DE CANAIS", "bass_up": "GRAVE +",
    "bass_down": "GRAVE −", "dimmer": "LUMINOSIDADE", "pink": "ROSA", "angle": "ÂNGULO", "picture": "IMAGEM",
    "game": "JOGO", "night": "NOITE", "tuner": "RÁDIO", "movie": "FILME", "brightness": "BRILHO", "clock": "RELÓGIO",
    "slow": "LENTO", "cancel": "CANCELAR", "help": "AJUDA", "apps": "APPS", "optical": "ÓPTICO", "speed_up": "VELOCIDADE +",
    "speed_down": "VELOCIDADE −", "surround": "SURROUND", "tv_power": "LIGA TV", "orange": "LARANJA", "purple": "ROXO",
    "input_hdmi": "HDMI", "light_off": "LUZ DESLIGADA", "light_on": "LUZ LIGADA", "humidity": "UMIDADE",
    "cool_hi": "FRIO ALTO", "cool_lo": "FRIO BAIXO", "heat_hi": "QUENTE ALTO", "heat_lo": "QUENTE BAIXO",
}

KEYS.update({
    "volumeup": ("vol_up", "VOL +"), "volumedown": ("vol_dn", "VOL −"), "voldn": ("vol_dn", "VOL −"), "vol_dwn": ("vol_dn", "VOL −"),
    "channelup": ("ch_up", "CANAL +"), "channeldown": ("ch_dn", "CANAL −"), "chup": ("ch_up", "CANAL +"),
    "chdown": ("ch_dn", "CANAL −"), "chdn": ("ch_dn", "CANAL −"), "prog+": ("ch_up", "CANAL +"), "prog-": ("ch_dn", "CANAL −"),
    "progup": ("ch_up", "CANAL +"), "progdown": ("ch_dn", "CANAL −"), "pageup": ("ch_up", "CANAL +"), "pagedown": ("ch_dn", "CANAL −"),
    "playpause": ("play_pause", "PLAY/PAUSA"), "fastforward": ("ff", "AVANÇO RÁPIDO"), "standby/on": ("power", "LIGA/DESL"),
    "power2": ("power", "LIGA/DESL"), "stop2": ("stop", "PARAR"), "nextsong": ("next", "PRÓXIMO"), "previoussong": ("prev", "ANTERIOR"),
    "esc": ("back", "VOLTAR"), "escape": ("back", "VOLTAR"), "cursor_up": ("up", "▲"), "cursor_down": ("down", "▼"),
    "cursor_left": ("left", "◀"), "cursor_right": ("right", "▶"), "arrow_up": ("up", "▲"), "arrow_down": ("down", "▼"),
    "arrow_left": ("left", "◀"), "arrow_right": ("right", "▶"), "nav_up": ("up", "▲"), "nav_down": ("down", "▼"),
    "nav_left": ("left", "◀"), "nav_right": ("right", "▶"), "muting": ("mute", "MUDO"), "tv_av": ("input", "ENTRADA"),
    "tvav": ("input", "ENTRADA"), "inputselect": ("input", "ENTRADA"), "input_select": ("input", "ENTRADA"),
    "temperature_up": ("temp_up", "TEMP +"), "temperature_down": ("temp_dn", "TEMP −"), "tempup": ("temp_up", "TEMP +"),
    "tempdown": ("temp_dn", "TEMP −"), "oscillation": ("swing", "ALETA / GIRAR"), "epg_guide": ("guide", "GUIA"),
    "program_guide": ("guide", "GUIA"), "last": ("last", "ÚLTIMO CANAL"), "recall": ("last", "ÚLTIMO CANAL"),
    "pre_ch": ("last", "ÚLTIMO CANAL"), "prech": ("last", "ÚLTIMO CANAL"), "previous_channel": ("last", "ÚLTIMO CANAL"),
})
KEYS.update({
    "p_max": ("ch_up", "CANAL +"), "p_min": ("ch_dn", "CANAL −"), "p+": ("ch_up", "CANAL +"), "p-": ("ch_dn", "CANAL −"),
    "p_up": ("ch_up", "CANAL +"), "p_down": ("ch_dn", "CANAL −"), "prog_up": ("ch_up", "CANAL +"), "prog_down": ("ch_dn", "CANAL −"),
    "program_up": ("ch_up", "CANAL +"), "program_down": ("ch_dn", "CANAL −"), "channel_+": ("ch_up", "CANAL +"),
    "channel_-": ("ch_dn", "CANAL −"), "ch_+": ("ch_up", "CANAL +"), "ch_-": ("ch_dn", "CANAL −"), "vol_+": ("vol_up", "VOL +"),
    "vol_-": ("vol_dn", "VOL −"), "volume+": ("vol_up", "VOL +"), "volume-": ("vol_dn", "VOL −"),
    "enter_ok": ("ok", "OK"), "ok/enter": ("ok", "OK"), "enter/ok": ("ok", "OK"),
    "color_red": ("red", "VERMELHO"), "color_green": ("green", "VERDE"), "color_yellow": ("yellow", "AMARELO"),
    "color_blue": ("blue", "AZUL"), "key_red": ("red", "VERMELHO"), "up_arrow": ("up", "▲"), "dn_arrow": ("down", "▼"),
    "down_arrow": ("down", "▼"), "ffwd": ("ff", "AVANÇO RÁPIDO"), "f_srch": ("ff", "AVANÇO RÁPIDO"), "r_srch": ("rew", "VOLTA RÁPIDO"),
    "fscan": ("ff", "AVANÇO RÁPIDO"), "rscan": ("rew", "VOLTA RÁPIDO"), "rev": ("rew", "VOLTA RÁPIDO"), "skip+": ("next", "PRÓXIMO"),
    "skip-": ("prev", "ANTERIOR"), "tv/video": ("input", "ENTRADA"), "tv/vcr": ("input", "ENTRADA"), "src": ("input", "ENTRADA"),
    "pwr_toggle": ("power", "LIGA/DESL"), "power_onoff": ("power", "LIGA/DESL"), "power/standby": ("power", "LIGA/DESL"),
    "mute_toggle": ("mute", "MUDO"), "menu_main": ("menu", "MENU"), "smart_hub": ("home", "INÍCIO"), "smarthub": ("home", "INÍCIO"),
})
LABELS.update({"unknown": "SEM NOME", "num_input": "DÍGITOS", "anynet": "ANYNET", "d_menu": "MENU DIGITAL", "p_size": "TAMANHO DA IMAGEM",
    "p_mode": "MODO DE IMAGEM", "pip": "PIP", "still": "CONGELAR", "dual_i_ii": "ÁUDIO I/II", "text_mix": "TEXTO", "tv_dtv": "TV DIGITAL",
    "random": "ALEATÓRIO", "shuffle": "ALEATÓRIO", "title": "TÍTULO", "program": "PROGRAMAR", "memory": "MEMÓRIA", "time": "HORA",
    "again": "DE NOVO", "band": "BANDA", "phono": "TOCA-DISCOS", "tape": "FITA", "cd": "CD", "dvd": "DVD", "vcr": "VÍDEO", "sat": "SAT",
    "stereo": "ESTÉREO", "favorite": "FAVORITOS", "sound": "SOM", "test": "TESTE", "tune+": "SINTONIA +", "tune-": "SINTONIA −"})
for i in range(10):
    KEYS["num_%d" % i] = (str(i), str(i)); KEYS["num%d" % i] = (str(i), str(i)); KEYS["digit_%d" % i] = (str(i), str(i))
    KEYS["btn_%d" % i] = (str(i), str(i)); KEYS["numeric_%d" % i] = (str(i), str(i))
KEYS_FLAT = {}
for k, v in KEYS.items():
    KEYS_FLAT.setdefault(k.replace("_", ""), v)


def norm(name):
    n = name.strip().lower().replace(" ", "_")
    n = re.sub(r"_+", "_", n)
    for pre in ("key_", "btn_", "ir_", "button_"):
        if n.startswith(pre) and len(n) > len(pre): n = n[len(pre):]; break
    if n in KEYS: return KEYS[n]
    n2 = n.replace("_", "")
    if n2 in KEYS_FLAT: return KEYS_FLAT[n2]
    if n in LABELS: return (None, LABELS[n])
    label = re.sub(r"^(KEY|BTN)_", "", name.strip(), flags=re.I)
    label = re.sub(r"[_]+", " ", label).upper()
    return (None, label[:22])


def le(s):
    b = [int(x, 16) for x in s.split()]
    v = 0
    for i, x in enumerate(b): v |= x << (8 * i)
    return v


def trim_raw(d):
    """Keeps the first frame and the following full-size frames (drops short repeat codes); max 3 frames."""
    frames, cur = [], []
    for i, x in enumerate(d):
        cur.append(x)
        if i % 2 == 1 and x >= 15000:
            frames.append(cur); cur = []
    if cur: frames.append(cur)
    if len(frames) <= 1: out = d
    else:
        first = len(frames[0]); keep = [frames[0]]
        for f in frames[1:]:
            if len(f) >= max(6, first // 2) and len(keep) < 3: keep.append(f)
            else: break
        out = [x for f in keep for x in f]
    out = [max(1, min(int(x), 200000)) for x in out]
    if len(out) % 2 == 0: out = out[:-1]
    return out[:600] if len(out) <= 600 else out[:599]


def _bits32(d, i):
    v = 0
    for b in range(32):
        m, sp = d[i + 2 * b], d[i + 2 * b + 1]
        if not 250 <= m <= 950: return None
        if sp >= 1100 and sp <= 2300: v |= 1 << b
        elif not 200 <= sp <= 950: return None
    if not 250 <= d[i + 64] <= 950: return None
    return v


def _frame(d, i):
    """NEC-like frame starting at i -> (kind, 32-bit data) or None."""
    if i + 67 > len(d): return None
    h1, h2 = d[i], d[i + 1]
    if 7500 <= h1 <= 10500 and 3500 <= h2 <= 5300: kind = "nec"
    elif 3800 <= h1 <= 5300 and 3800 <= h2 <= 5300: kind = "sam"
    else: return None
    v = _bits32(d, i + 2)
    return None if v is None else (kind, v)


def decode_raw(freq, d):
    """Recorded NEC / Samsung32 signals -> parsed protocol (lets them join brand families). None if not sure."""
    if not 35000 <= freq <= 41000 or len(d) < 67: return None
    f = _frame(d, 0)
    if not f: return None
    i = 67
    while i < len(d):
        if d[i] < 15000: return None
        i += 1                                    # gap
        if i >= len(d): break
        if 7500 <= d[i] <= 10500 and i + 2 < len(d) and 1800 <= d[i + 1] <= 2700 and 300 <= d[i + 2] <= 950:
            i += 3; continue                      # NEC "still held" repeat code
        g = _frame(d, i)
        if not g or g != f: return None
        i += 67
    kind, v = f
    b0, b1, b2, b3 = v & 0xFF, (v >> 8) & 0xFF, (v >> 16) & 0xFF, (v >> 24) & 0xFF
    if kind == "sam":
        if b0 == b1 and b2 ^ b3 == 0xFF: return ["P", "Samsung32", b0, b2]
        return None
    if b0 ^ b1 == 0xFF and b2 ^ b3 == 0xFF: return ["P", "NEC", b0, b2]
    return ["P", "NECext", b0 | (b1 << 8), b2 | (b3 << 8)]


def make_btn(name, sig):
    key, label = norm(name)
    if sig[0] == "R":
        p = decode_raw(sig[1], sig[2])
        if p: sig = p
    return [key or "", label, sig, name.strip()[:40]]


def parse_ir(path, csv=False):
    txt = open(path, encoding="utf-8", errors="replace").read()
    buttons, notes, cur = [], [], None
    def flush():
        if cur and cur.get("name") and cur.get("type"):
            buttons.append(dict(cur))
    for raw in txt.splitlines():
        line = raw.strip()
        if not line: continue
        if line.startswith("#"):
            t = line.lstrip("#").strip()
            if t and not cur and not t.lower().startswith(("filetype", "version", "autogenerated")):
                notes.append(t)
            continue
        if ":" not in line: continue
        k, v = line.split(":", 1)
        k, v = k.strip().lower(), v.strip()
        if k == "name":
            flush(); cur = {"name": v}
        elif cur is None:
            continue
        elif k == "data":
            cur["data"] = cur.get("data", []) + [abs(int(float(x))) for x in v.split() if re.match(r"^-?\d+(\.\d+)?$", x)]
        else:
            cur[k] = v
    flush()
    out = []
    for b in buttons:
        if b["type"] == "parsed":
            if "protocol" not in b or "address" not in b or "command" not in b: continue
            try: sig = ["P", b["protocol"], le(b["address"]), le(b["command"])]
            except ValueError: continue
            # _Converted_/CSV wrote NEC-with-subdevice commands without the inverted byte that real remotes send
            if csv and sig[1] == "NECext" and (sig[3] >> 8) == 0:
                sig[3] |= (~sig[3] & 0xFF) << 8
        elif b["type"] == "raw":
            d = [x for x in b.get("data", []) if x > 0]
            if len(d) < 4: continue
            sig = ["R", int(float(b.get("frequency", 38000))), trim_raw(d)]
        else:
            continue
        out.append(make_btn(b["name"], sig))
    return out, notes


# ------------------------------------------------------------------ LIRC

SKIP_ENC = ("XMP", "RCMM", "GRUNDIG", "BO", "SERIAL", "SPACE_FIRST", "GOLDSTAR")


def num(x):
    x = x.strip()
    try:
        return int(x, 16) if x.lower().startswith("0x") else int(x)
    except ValueError:
        return None


def rev_bits(v, n):
    r = 0
    for i in range(n):
        if v >> i & 1: r |= 1 << (n - 1 - i)
    return r


def lirc_encode(r, code):
    """One button of a lircd.conf remote -> list of durations (starts with a mark)."""
    out = []
    def pulse(t):
        if t <= 0: return
        if out and len(out) % 2 == 1: out[-1] += t
        else: out.append(t)
    def space(t):
        if t <= 0: return
        if not out: return
        if len(out) % 2 == 0: out[-1] += t
        else: out.append(t)
    flags = r["flags"]
    bip = "RC5" in flags or "SHIFT_ENC" in flags or "RC6" in flags
    reverse = "REVERSE" in flags
    pone, sone = r.get("one", (0, 0)); pzero, szero = r.get("zero", (0, 0))
    pre_bits, bits, post_bits = r.get("pre_data_bits", 0), r.get("bits", 0), r.get("post_data_bits", 0)
    allb = pre_bits + bits + post_bits
    rc6 = r.get("rc6_mask", 0)
    def data(v, n, done):
        if reverse: v = rev_bits(v, n)
        for i in range(n):
            gi = done + i                     # global index, 0 = first bit sent
            gmask = 1 << (allb - 1 - gi)
            bit = (v >> (n - 1 - i)) & 1
            dbl = 2 if (rc6 & gmask) else 1
            if bit:
                if bip: space(sone * dbl); pulse(pone * dbl)
                else: pulse(pone); space(sone)
            else:
                pulse(pzero * dbl); space(szero * dbl)
    if "header" in r: pulse(r["header"][0]); space(r["header"][1])
    pulse(r.get("plead", 0))
    if pre_bits:
        data(r.get("pre_data", 0), pre_bits, 0)
        if "pre" in r: pulse(r["pre"][0]); space(r["pre"][1])
    data(code, bits, pre_bits)
    if post_bits:
        if "post" in r: pulse(r["post"][0]); space(r["post"][1])
        data(r.get("post_data", 0), post_bits, pre_bits + bits)
    pulse(r.get("ptrail", 0))
    if "foot" in r: space(r["foot"][1]); pulse(r["foot"][0])
    if len(out) % 2 == 0: out = out[:-1]
    if not out: return None
    reps = min(2, r.get("min_repeat", 0))
    if reps:
        frame = sum(out)
        gap = r.get("gap", 40000)
        sp = max(5000, gap - frame) if "CONST_LENGTH" in flags else gap
        one = list(out)
        for _ in range(reps): out = out + [sp] + one
    return out


def parse_lirc(path):
    """Returns [(remote name, buttons, notes)] for every 'begin remote' in the file."""
    txt = open(path, encoding="latin-1", errors="replace").read()
    notes, lines = [], txt.splitlines()
    dev = ""
    for i, l in enumerate(lines):
        if "devices being controlled" in l.lower():
            dev = l.split(":", 1)[1].strip() if ":" in l else ""
            if i + 1 < len(lines) and lines[i + 1].strip() and not lines[i + 1].lstrip().startswith(("#", "begin")):
                dev += " " + lines[i + 1].strip()
            break
    for l in lines:
        s = l.strip()
        if s.lower().startswith(("# brand:", "# model no", "# model:")):
            notes.append(s.lstrip("# ").strip())
    if dev and dev.lower() not in ("unknown", "?"): notes.append("Aparelho: " + dev)
    res = []
    r, section, rawname, rawdata = None, None, None, []
    def raw_flush():
        nonlocal rawname, rawdata
        if r is not None and rawname and len(rawdata) >= 4:
            d = rawdata if len(rawdata) % 2 == 1 else rawdata[:-1]
            r["btns"].append(make_btn(rawname, ["R", r.get("frequency", 38000), trim_raw(d)]))
        rawname, rawdata = None, []
    for l in lines:
        s = l.split("#", 1)[0].strip()
        if not s: continue
        w = s.split()
        lw = w[0].lower()
        if lw == "begin" and len(w) > 1:
            if w[1].lower() == "remote": r = {"flags": "", "btns": [], "name": ""}
            elif w[1].lower() == "codes": section = "codes"
            elif w[1].lower() == "raw_codes": section = "raw"
            continue
        if lw == "end" and len(w) > 1:
            if w[1].lower() == "raw_codes": raw_flush(); section = None
            elif w[1].lower() == "codes": section = None
            elif w[1].lower() == "remote" and r is not None:
                if r["btns"]: res.append((r["name"], r["btns"]))
                r = None
            continue
        if r is None: continue
        if section == "codes":
            if any(e in r["flags"] for e in SKIP_ENC) or r.get("bits", 0) <= 0: continue
            if len(w) < 2: continue
            c = num(w[1])
            if c is None: continue
            try:
                d = lirc_encode(r, c)
            except Exception:
                d = None
            if d and len(d) >= 3:
                r["btns"].append(make_btn(w[0], ["R", r.get("frequency", 38000), trim_raw(d)]))
            continue
        if section == "raw":
            if lw == "name":
                raw_flush(); rawname = w[1] if len(w) > 1 else None
            else:
                rawdata += [v for v in (num(x) for x in w) if v is not None and v > 0]
            continue
        # header fields
        vals = [num(x) for x in w[1:]]
        vals = [v for v in vals if v is not None]
        if lw == "name": r["name"] = " ".join(w[1:])
        elif lw == "flags": r["flags"] = " ".join(w[1:]).upper()
        elif lw in ("bits", "pre_data_bits", "post_data_bits", "plead", "ptrail", "gap", "min_repeat", "frequency") and vals:
            r[lw] = vals[0]
        elif lw in ("pre_data", "post_data", "rc6_mask") and vals:
            r[lw] = vals[0]
        elif lw in ("header", "one", "zero", "pre", "post", "foot") and len(vals) >= 2:
            r[lw] = (vals[0], vals[1])
    return res, notes, dev


# ------------------------------------------------------------------ brands

POPULAR = ["Samsung", "LG", "Philco", "TCL", "Philips", "Sony", "AOC", "Semp", "Panasonic", "Multilaser", "Britania",
           "Springer", "Midea", "Gree", "Elgin", "Electrolux", "Consul", "Brastemp", "Carrier", "Agratto", "Komeco",
           "Fujitsu", "Daikin", "Hitachi", "Epson", "BenQ", "Xiaomi", "JBL", "Mondial", "Arno", "Hisense", "Toshiba",
           "Sharp", "Pioneer", "Yamaha", "Sky", "Claro", "Roku", "Apple", "Amazon", "Mox", "Ventisol", "Positivo"]
BRAND_FIX = {"lg": "LG", "tcl": "TCL", "aoc": "AOC", "jbl": "JBL", "jvc": "JVC", "benq": "BenQ", "rca": "RCA",
             "nec": "NEC", "hp": "HP", "ge": "GE", "bose": "Bose", "sky": "Sky", "tivo": "TiVo", "dish": "Dish",
             "directv": "DirecTV", "britania": "Britânia", "semp": "Semp", "cce": "CCE", "hq": "HQ", "nad": "NAD",
             "teac": "TEAC", "akai": "Akai", "aiwa": "Aiwa", "philco": "Philco", "gree": "Gree",
             "sony": "Sony", "sharp": "Sharp", "midea": "Midea", "elgin": "Elgin"}


def bkey(b):
    return re.sub(r"[^a-z0-9]", "", b.lower().replace("&", "and"))


def nice_brand(b):
    b = b.replace("_", " ").strip(" -.")
    k = bkey(b)
    if k in BRAND_FIX: return BRAND_FIX[k]
    if b.islower() or (b.isupper() and len(b) > 4): return " ".join(w.capitalize() for w in b.split())
    return b


def main(flipper, dst, converted=False, lirc=None, community=None):
    os.makedirs(dst, exist_ok=True)
    cats = {name: {} for name, _ in CATEGORIES}        # cat -> brandkey -> [models]
    names = {}                                         # brandkey -> display name (first seen wins)
    seen = {}                                          # (cat, brandkey) -> set of fingerprints
    blob = bytearray()
    stats = {"m": 0, "b": 0, "dup": 0}
    per_src = {}
    fams = {}                                          # (brand, protocol, address) -> command -> button
    pending = []                                       # (model entry, its families)

    def add(cat, brand, label, btns, notes, src):
        if len(btns) < 1: return
        bk = bkey(brand) or "semmarca"
        names.setdefault(bk, nice_brand(brand) or "Sem marca")
        fp = hash(tuple(sorted(json.dumps(b[2], separators=(",", ":")) for b in btns)))
        s = seen.setdefault((cat, bk), set())
        if fp in s: stats["dup"] += 1; return
        s.add(fp)
        data = zlib.compress(json.dumps(btns, ensure_ascii=False, separators=(",", ":")).encode("utf-8"), 9)
        off = len(blob); blob.extend(data)
        protos = sorted({b[2][1] if b[2][0] == "P" else "RAW" for b in btns})
        freqs = sorted({b[2][1] for b in btns if b[2][0] == "R"})
        info = {"p": protos, "s": src}
        if freqs: info["f"] = freqs[:3]
        note = " · ".join(n for n in notes if len(n) > 2)[:400]
        if note: info["n"] = note
        entry = [label, len(btns), off, len(data), info]
        cats[cat].setdefault(bk, []).append(entry)
        stats["m"] += 1; stats["b"] += len(btns)
        fks = set()
        for b in btns:
            sg = b[2]
            if sg[0] != "P": continue
            fk = (bk, sg[1], sg[2])
            fks.add(fk)
            fam = fams.setdefault(fk, {})
            ck = sg[3]
            old = fam.get(ck)
            if old is None or (not old[0] and b[0]) or (old[1] == "SEM NOME" and b[1] != "SEM NOME"):
                fam[ck] = [b[0], b[1], sg, b[3]]
        if fks: pending.append((entry, tuple(sorted(fks, key=str))))
        per_src[src] = per_src.get(src, 0) + 1

    # 1. Flipper, pastas por categoria; depois os controles deste repositório (pasta remotes/, CC0)
    for root, src, folder, cat in [(r, s, f, c) for r, s in ((flipper, "Flipper-IRDB"), (community, "KAMUI Control")) if r
                                   for f, c in FOLDERS.items()]:
        base = os.path.join(root, folder)
        if not os.path.isdir(base): continue
        for dp, dn, fn in os.walk(base):
            dn.sort()
            for f in sorted(fn):
                if not f.lower().endswith(".ir"): continue
                p = os.path.join(dp, f)
                parts = os.path.relpath(p, base).replace("\\", "/").split("/")
                brand = parts[0][:-3] if len(parts) == 1 else parts[0]
                label = "/".join(parts[1:])[:-3] if len(parts) > 1 else "Controle"
                label = label.replace("_", " ").strip()
                if label.lower().startswith(brand.replace("_", " ").lower()): label = label[len(brand):].strip(" -_/")
                try: btns, notes = parse_ir(p)
                except Exception as e: print("ERRO", p, e); continue
                add(cat, brand, label or "Controle padrão", btns, notes, src)

    # 2. Flipper/_Converted_ (only when asked)
    conv = os.path.join(flipper, "_Converted_") if converted else ""
    variant = {}
    for sub in ("CSV", "IR_Plus", "Pronto"):
        base = os.path.join(conv, sub)
        if not conv or not os.path.isdir(base): continue
        for dp, dn, fn in os.walk(base):
            dn.sort()
            for f in sorted(fn):
                if not f.lower().endswith(".ir"): continue
                p = os.path.join(dp, f)
                parts = os.path.relpath(p, base).replace("\\", "/").split("/")
                if len(parts) < 3: continue
                brand = parts[1]
                if brand.startswith("("): brand = "Genérico"
                try: btns, notes = parse_ir(p, csv=(sub == "CSV"))
                except Exception as e: print("ERRO", p, e); continue
                if not btns: continue
                keys = [b[0] for b in btns]
                if sub == "CSV" and len(parts) >= 4:
                    dtype = parts[2].replace("_", " ")
                    cat = guess_cat(dtype, keys)
                    n = variant[(cat, bkey(brand))] = variant.get((cat, bkey(brand)), 0) + 1
                    label = dtype.replace("Unknown ", "").strip().title() + " · variante %d" % n
                else:
                    model = "/".join(parts[2:])[:-3].replace("_", " ").strip()
                    cat = guess_cat(model + " " + " ".join(notes), keys)
                    label = model or "Controle"
                add(cat, brand, label, btns, notes, "Flipper-IRDB (convertidos)")

    # 3. LIRC
    if lirc and os.path.isdir(lirc):
        for dp, dn, fn in os.walk(lirc):
            dn.sort()
            for f in sorted(fn):
                p = os.path.join(dp, f)
                parts = os.path.relpath(p, lirc).replace("\\", "/").split("/")
                if len(parts) < 2 or f.lower().endswith((".jpg", ".png", ".gif", ".txt", ".html", ".md", ".pdf", ".py", ".sh")): continue
                brand = parts[0]
                try: remotes, notes, dev = parse_lirc(p)
                except Exception as e: print("ERRO", p, e); continue
                base_label = re.sub(r"\.(lircd\.conf|conf|lircd|cfg)$", "", "/".join(parts[1:]), flags=re.I).replace("_", " ")
                for rname, btns in remotes:
                    keys = [b[0] for b in btns]
                    label = base_label if len(remotes) == 1 or not rname else base_label + " · " + rname.replace("_", " ")
                    cat = guess_cat(dev + " " + label + " " + rname, keys)
                    add(cat, brand, label.strip() or "Controle", btns, notes, "LIRC")

    # complete each model with the buttons of its "siblings" (same brand, same protocol and device address)
    blocks, completed, extra_total = {}, 0, 0
    for entry, fks in pending:
        allb = []
        for fk in fks: allb.extend(fams[fk].values())
        if len(allb) < entry[1] + 3: continue
        if fks not in blocks:
            data = zlib.compress(json.dumps(allb, ensure_ascii=False, separators=(",", ":")).encode("utf-8"), 9)
            blocks[fks] = [len(blob), len(data), len(allb)]
            blob.extend(data)
        entry[4]["x"] = blocks[fks]
        completed += 1; extra_total += len(allb) - entry[1]
    print("completados", completed, "familias", len(blocks), "botoes extras (aprox.)", extra_total)

    index = {"v": 3, "source": "Flipper-IRDB (CC0-1.0)" + (", KAMUI Control remotes (CC0-1.0)" if "KAMUI Control" in per_src else "") + (", Flipper-IRDB/_Converted_" if converted else "") + (", LIRC" if lirc else ""),
             "models": stats["m"], "buttons": stats["b"], "cats": []}
    def order(bk):
        n = names[bk]
        pop = next((i for i, p in enumerate(POPULAR) if bkey(p) == bk), 999)
        return (pop, n.lower())
    for name, kind in CATEGORIES:
        c = cats[name]
        if not c: continue
        brands = [{"n": names[bk], "m": sorted(c[bk], key=lambda m: m[0].lower())} for bk in sorted(c, key=order)]
        index["cats"].append({"name": name, "kind": kind, "brands": brands})
    with open(os.path.join(dst, "kc_index.json"), "w", encoding="utf-8") as f:
        json.dump(index, f, ensure_ascii=False, separators=(",", ":"))
    with open(os.path.join(dst, "kc_codes.bin"), "wb") as f:
        f.write(blob)
    print("modelos", stats["m"], "botoes", stats["b"], "repetidos", stats["dup"], "codes.bin", len(blob),
          "index", os.path.getsize(os.path.join(dst, "kc_index.json")), per_src)
    for c in index["cats"]:
        print(" ", c["name"], len(c["brands"]), "marcas", sum(len(b["m"]) for b in c["brands"]), "modelos")


if __name__ == "__main__":
    import argparse
    ap = argparse.ArgumentParser(description="Builds KAMUI Control's offline code base.")
    ap.add_argument("flipper"); ap.add_argument("assets")
    ap.add_argument("--converted", action="store_true"); ap.add_argument("--lirc")
    here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    ap.add_argument("--remotes", default=os.path.join(here, "remotes"), help="extra remotes, same layout as Flipper-IRDB")
    a = ap.parse_args()
    main(a.flipper, a.assets, a.converted, a.lirc, a.remotes)
