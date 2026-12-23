# GMZ protocol (version 1)

How GeigerOS 2 talks to the GMZ Connect app and to the web interface. Both use the **same JSON commands**, so every
function exists only once in the firmware (`Api.cpp`). Only the transport differs.

| | Bluetooth LE (app) | Wi-Fi (web interface) |
|---|---|---|
| Commands | characteristic *Command* / *Response* | WebSocket `/ws` |
| Live values | characteristic *Live*, binary | WebSocket, JSON `{"ev":"live",…}` |
| Firmware | characteristic *Data* | `POST /update` |
| Access | pairing with a 6-digit code shown on the device | Wi-Fi password, then a 6-digit PIN shown on the device |

## Device identity

Every device reports which hardware it is. Apps must read this before anything else.

```json
{"proto":1,"hw":"GMZ-06","rev":2,"fw":"2.0.0","sn":"9003776","name":"GMZ-9003776","flash":16}
```

| Field | Meaning |
|---|---|
| `proto` | Protocol version. An app that doesn't know it must ask for an app update and send no commands |
| `hw` | Hardware model. **Firmware is only compatible if its `hw` is identical** |
| `rev` | Board revision, written by the factory test. `0` = unknown, such a device only accepts firmware whose lowest revision is 0 |
| `fw` | GeigerOS version |
| `sn` | Serial number of the ESP32 core, from its factory MAC address. It never changes |
| `name` | Name given by the user, `GMZ-<sn>` by default |

## Bluetooth LE

The device advertises with the fixed name **`GMZ-<sn>`**, e.g. `GMZ-9003776`, even if the user has changed `name`. Its own Wi-Fi network has the
same name.

Service `7a0b0001-6d5a-4e0c-9a1e-474d5a303600`. Characteristics have the same UUID with another first group:

| Characteristic | First group | Properties | Content |
|---|---|---|---|
| Identity | `7a0b0002` | read, no pairing needed | JSON as above |
| Live | `7a0b0003` | notify, authenticated | 28 bytes, see below, once per second |
| Command | `7a0b0004` | write, authenticated | JSON, framed |
| Response | `7a0b0005` | notify, authenticated | JSON, framed |
| Data | `7a0b0006` | write without response, authenticated | firmware data |

**Framing.** A JSON text is split into packets of at most MTU − 3 bytes. The first byte of each packet is `0x01` if more
packets follow and `0x00` for the last one. A message has at most 2048 bytes.

**Live** (little endian):

| Offset | Type | Value |
|---:|---|---|
| 0 | u8 | layout version, 1 |
| 1 | u8 | flags: bit 0 external tube, 1 charging, 2 SD card, 3 alarm, 4 timed count running, 5 calibration running, 6 sound, 7 Wi-Fi |
| 2 | u8 | battery in % |
| 3 | u8 | level 0–4 |
| 4 | u32 | CPM of the selected tube |
| 8 | u32 | counts of the selected tube |
| 12 | f32 | dose rate in µSv/h |
| 16 | f32 | total dose in µSv |
| 20 | f32 | maximum dose rate in µSv/h |
| 24 | u16 | tube voltage in V |
| 26 | u16 | CPS |

Values are always in Sievert units. The receiver converts them to Rem if the user wants that.

## Commands

Request: `{"id":7,"cmd":"set","key":"brightness","value":80}`.
Answer: `{"id":7,"ok":true,…}` or `{"id":7,"ok":false,"err":"range"}`.

| Command | Parameters | Effect |
|---|---|---|
| `info` | – | identity, free memory, uptime, SD card, Wi-Fi state |
| `get` | – | all settings as `{"set":{…}}`, see [Settings](#settings) |
| `set` | `key`, `value` | changes one setting |
| `time` | `t` (local time, seconds since 1970) | sets the clock |
| `reset` | `what`: `dose`, `max`, `counts` | clears values |
| `history` | `sec` (optional) | `cpm`: mean CPM of up to 60 past minutes, oldest first. With `sec` = `true` instead `sec`: the CPM in each of up to 120 past seconds |
| `count.start` | `min` (1–995), `sd` | starts a timed count, with a log on the SD card if `sd` is `true` |
| `count.stop` | – | stops it |
| `count.get` | – | `state` (`idle`, `running`, `done`), `min`, `s` elapsed, `counts`, `cpm`, `err` (relative, 1 σ), `rate` in µSv/h, `file` |
| `cal.start` | `min` (1–240, per tube) | starts the calibration of the selected external tube against the internal one |
| `cal.get` | – | `state` (`idle`, `settling`, `running`, `done`, `failed`), `why` (`internal`/`external`: no pulses, `counts`: too few, `range`), `progress` in %, `left` in s, `int` and `ext` in CPM, `factor` in µSv/h per CPM, `err` (relative, 2 σ) |
| `cal.apply` / `cal.stop` | – | stores or discards the result |
| `files` | `skip` | up to 20 logs on the SD card as `files:[{name,size}]`, `more`: there are others |
| `file` | `name`, `pos` | up to 1024 bytes as `text`, `next`: position of the next part, `size` |
| `file.delete` | `name` | deletes a log |
| `fw.begin` | `header`: the first 128 bytes of the package, Base64 | starts an update over Bluetooth. Answers `pos` and `window` |
| `fw.end` / `fw.abort` | – | checks, activates and restarts, or cancels |
| `wifi` | `mode`, `ssid`, `pass` | `off`, `ap` (own network) or `sta` (joins a network) |
| `wifi.get` | – | `mode`, `ssid`, `ip`, `connected`. Over Bluetooth also `pass` of the device's own network. The password of another network is never sent |
| `wifi.scan` | – | `nets:[{ssid,rssi,open}]`, takes about 3 s |
| `silence` | – | silences the alarm until the values fall below the limits |
| `beep` | – | finds the device: sound and LED |
| `restart` / `off` | – | restarts or switches off |
| `factory` | `confirm`: `true` | restores the factory settings |

`info` additionally answers `uptime` in s, `cycles` (charging cycles of the battery, a number like 12.4), `heap`, `heapMin` in bytes, `cpu0`, `cpu1` in %, `sd` (0 no card, 1 ready, 2 error), `sdMB`,
`sdUsed`, `vbat` in V, `ip`, `rssi`, `time`, `tested` and `tubes` (names of the external tubes).

Errors (`err`): `unknown` command, `json`, `key`, `range` (value not allowed), `card`, `state`, `busy`, `memory`, `confirm`, `auth`,
`wifi`, and for updates `package`, `model`, `revision`, `size`, `flash`, `checksum`, `interrupted`.

Events from the device:

| Event | Meaning |
|---|---|
| `{"ev":"alarm","rate":…,"dose":…}` | an alarm has started, in µSv/h and µSv |
| `{"ev":"count"}` / `{"ev":"cal"}` | a timed count or a calibration has finished. Read it with `count.get` / `cal.get` |
| `{"ev":"fw","pos":…}` | bytes of an update that have been written |
| `{"ev":"set","key":…}` | a setting was changed, by the user on the device or by another client |

## Settings

| Key | Type | Values |
|---|---|---|
| `name` | text | 1–20 bytes in UTF-8, default `GMZ-<sn>`. Shown in the app and the web interface, doesn't change the Bluetooth name |
| `lang` | number | 0 English, 1 German, 2 French, 3 Spanish, 4 Italian, 5 Dutch |
| `unit` | number | 0 Sievert, 1 Rem (1 µSv = 0.1 mRem). Only for the display and logs |
| `time12` | bool | 12-hour clock |
| `avg` | number | averaging: 0 automatic, 1 fast (5 s), 2 normal (60 s), 3 slow (180 s) |
| `input` | number | 0 internal, 1 external tube |
| `tube` | number | model of the external tube: 0 SBM-20, 1 SBM-19/STS-6, 2 15 mm type B, 3 Ludlum 44-9, 4 custom |
| `cDead`, `cVolts`, `cFactor` | number | custom tube: dead time 10–5000 µs, voltage 250/300/350/400/450 V, 0.00005–0.5 µSv/h per CPM |
| `factor` | number or `null` | factor of the selected external tube. `null` returns to the data sheet value |
| `calibrated` | bool, read only | `factor` comes from a calibration |
| `sound`, `led` | bool | click and flash for every pulse |
| `alarmRate` | number | 1–1000 µSv/h |
| `alarmDose` | number | 1–10000 µSv |
| `bright` | number | 5–100 % |
| `timeout` | number | display off after 0–60 minutes, 0 = never |
| `accent` | number | 0 violet, 1 blue, 2 cyan, 3 green, 4 yellow, 5 orange, 6 red, 7 pink |
| `flip` | bool | display turned by 180° |
| `view` | number | main view: 0 ring, 1 needle, 2 CPM, 3 dosimeter (total dose) |
| `save` | bool | power saving |
| `ble` | bool | Bluetooth on. The app loses the connection when it switches this off |
| `wifi`, `ssid` | read only | changed with the command `wifi` |

## Wi-Fi

Bluetooth pauses while Wi-Fi is on, because the memory isn't enough for both. A connected app stays connected until a browser opens the first
connection, or until less than 12 KB of memory are free. Then the device ends the connection and doesn't advertise until Wi-Fi is off again.

The web interface is served at `http://192.168.4.1` in the device's own network, otherwise at the address shown on the display and at
`http://gmz-<sn>.local`. Everything apart from the page itself needs a login:

1. The browser opens `/ws` and sends `{"id":1,"cmd":"auth","token":"…"}` with the token of an earlier login, or `{"id":1,"cmd":"hello"}`.
2. After `hello` the device answers with its identity and shows a 6-digit PIN on its display. The browser sends `{"id":2,"cmd":"auth","pin":"123456"}`.
3. The answer to a successful `auth` contains `token` and the identity. The browser stores the token.

After 5 wrong PINs the device refuses logins for one minute (`err`: `auth`, `wait`: seconds). Until the login succeeds, all other commands are
answered with `auth` and no live values are sent.

Live values: `{"ev":"live","flags":…,"bat":…,"level":…,"cpm":…,"counts":…,"rate":…,"dose":…,"max":…,"volts":…,"cps":…,"err":…}`, once per
second, with the same meaning as over Bluetooth. `err` is the relative standard deviation of `cpm`.

| Request | Header | Content |
|---|---|---|
| `POST /update` | `X-Token` | the whole `.gmz` file as body. Answer: `{"ok":true}` or `{"ok":false,"err":"model"}` |
| `GET /log?name=…` | `X-Token` | a complete log file |

## Firmware packages (`.gmz`)

Updates over Bluetooth, Wi-Fi and SD card use the same file: a header of 128 bytes, followed by the ESP32 application image.

| Offset | Type | Value |
|---:|---|---|
| 0 | char[4] | `GMZF` |
| 4 | u16 | header version, 1 |
| 6 | u16 | lowest protocol version of the app that can control this firmware |
| 8 | char[16] | hardware model, e.g. `GMZ-06` |
| 24 | u8 | lowest compatible board revision |
| 25 | u8 | highest compatible board revision |
| 26 | u16 | kind: 0 GeigerOS, 1 factory test |
| 28 | char[16] | version, e.g. `2.0.0` |
| 44 | u32 | size of the image |
| 48 | u8[32] | SHA-256 of the image |
| 80 | – | reserved, zero |

The device checks the model and revision **before it erases anything**, and the SHA-256 before it activates the new
version. The new version must start properly once and confirm itself, otherwise the bootloader returns to the old one.

**Transfer over Bluetooth.** After `fw.begin`, the app writes *Data* packets: u32 position, then the bytes of the image (without the header, so
position 0 is offset 128 of the file). It starts at `pos` and never sends more than `window` bytes beyond the last position the device has
reported with `{"ev":"fw","pos":…}` (about every 4096 bytes and at the end). If the reported position doesn't increase for 5 s, the app continues
from that position again. After an interruption, `fw.begin` with the same header within 5 minutes returns the position to continue from.
`fw.end` is only sent when the reported position equals the size of the image.

**Releases.** Every firmware release `v…` contains `firmware.json`, which the app reads to find a compatible version:

```json
{"schema":1,"version":"2.0.0","builds":[
  {"hw":"GMZ-06","revMin":0,"revMax":255,"file":"GeigerOS-2.0.0-GMZ-06.gmz","size":0,"sha256":"…"}
]}
```

App releases have tags `app-v…`. If there is no build for the model of the connected device, the app doesn't offer the update.
