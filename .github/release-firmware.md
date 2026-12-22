
---

### Files
| File | Use it for |
|---|---|
| `GeigerOS-{version}-GMZ-06.gmz` | **Update** with the app, the web interface or the SD card, if GeigerOS 2 is already on the device |
| `GeigerOS-{version}-GMZ-06_full.bin` | **First installation** and change from GeigerOS 1.x, by USB at address `0x0`. Erases the settings and the touch calibration |
| `GMZ-06-FactoryTest-{version}_full.bin` | Hardware test of a newly built board, by USB at address `0x0` |
| `firmware.json` | List of the compatible hardware, read by the app |
| `SHA256SUMS.txt` | Checksums |

GeigerOS 2 needs the 16 MB flash of the GMZ-06. Step-by-step instructions: [Install the firmware](README.md#install-the-firmware)

⚠️ The device generates up to about 450 V and is not a calibrated dosimeter.

Licensed under CC BY-NC-SA 4.0, commercial use only by written agreement, see [LICENSING.md](LICENSING.md). The compiled firmware contains third-party software under its own licences, see [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
