# Basher (lock / unlock gamit ang boses)

Offline na app (walang internet na kailangan) na tuloy-tuloy na nakikinig, gamit ang
**AI speech recognition** (Vosk neural network). Sinusunod lang ang command kapag:
buong salita ang narinig, wala nang ibang salita, at sigurado ang AI (default 85%).
Hindi ito nagre-react sa ingay, musika o TV.

| Sasabihin (default) | Gagawin |
|---|---|
| **"phone off"** | I-lock at patayin ang screen |
| **"phone on"**  | Buksan ang screen at ang lock screen |
| **"record"**    | Mag-record ng audio (WAV). Ulitin para itigil. |
| **"video"**     | Mag-video sa **back camera**, kahit naka-lock/patay ang screen. Ulitin para itigil. |

**Tunog at vibration kapag sumunod:** OFF = dalawang pababang beep + isang mahabang vibrate;
ON = dalawang pataas na beep + dalawang maikling vibrate; mababang beep = narinig pero
hindi nagawa (hal. naka-off ang Accessibility). Media volume ang gamit ng beep.

Pwedeng palitan ang mga salita sa loob ng app (English na salita lang).

## Pag-build
Kusang dina-download ng GitHub Actions ang AI model. Kung sa sariling PC ka magbu-build,
patakbuhin muna ang `./get-model.sh`.

## Pagkuha ng APK
GitHub → tab na **Actions** → "Build Basher APK" → pinakabagong run →
i-download ang **Basher-apk** (zip), i-extract, at i-install ang `Basher.apk`.

## Setup sa cellphone (isang beses lang)
1. Buksan ang app → payagan ang **Mikropono** at **Notification**.
2. Pindutin ang hakbang 2 → **Accessibility** → *Basher* → **ON**.
   Ito ang dahilan kung bakit kusang babalik ang app kahit i-restart ang cellphone.
3. Pindutin ang hakbang 3 → **Allow** (huwag i-battery optimize).
   **Kung ayaw gumana ng "Allow"** (may lumalabas na *"an app is obscuring a permission
   request"*): isara muna ang lumulutang na video (YouTube picture-in-picture), chat head,
   screen filter / blue-light app o screen recorder, saka pindutin ulit ang Allow.
4. Pindutin ang hakbang 4 → **Device Admin** → Activate. Hindi na basta ma-uninstall ang app
   hangga't hindi ito ino-off sa Settings → Security → Device admin apps.
5. Sa Xiaomi / Oppo / Vivo / Realme / Huawei: i-on din ang **Autostart** ng app
   at i-"lock" ang app sa Recents, kung hindi ay pinapatay ng phone ang app.

## Gawing "system app"
Kailangan ng **root** (hal. Magisk) para mailipat ang app sa `/system/priv-app`.
Kung walang root, ang Accessibility + Device Admin + Autostart ang pinakamalapit:
kusang bumabalik pagka-restart at hindi basta matatanggal.

## Tungkol sa record at video
* **Record (audio):** sabihin ang command para magsimula, ulitin para itigil. Patuloy pa ring
  nakikinig ang app habang nagre-record, kaya marinig nito ang pang-stop. WAV file ang output.
* **Video:** back camera, walang preview, gumagana kahit naka-lock. **Walang tunog ang video** —
  nakalaan ang mikropono sa pakikinig para marinig ang pang-stop na command.
* **Saan napupunta ang files:** sa storage ng app (`Android/data/com.androidcommand.voice/files/`),
  `Music/Basher/REC_*.wav` at `Movies/VID_*.mp4`. Mababasa ito sa File Manager; nabubura kapag
  na-uninstall ang app. Buksan ang app para makita ang status (anong na-record).
* Kailangang payagan ang **Camera** para sa video. Walang camera = record/off/on lang ang gagana.
* Single-letter na "R" / "V" ay hindi maaasahan ng AI, kaya "record" at "video" ang default.

## Mga limitasyon (galing sa Android, hindi maiiwasan ng kahit anong app)
* **Hindi kayang mag-record kapag TOTOONG patay (power off) ang cellphone** — patay ang mic at
  camera kapag patay ang phone. Ang ibig sabihin ng "kahit naka-off" dito ay naka-lock / patay
  ang screen, hindi power-off.
* Sa ilang Xiaomi/Oppo/Vivo/Huawei, may dagdag na "camera/mic habang naka-lock" o autostart na
  permiso na kailangang i-on, kung hindi hahadlangan ang record/video habang naka-lock.
* Hindi kayang i-**power off** nang buo ang phone gamit ang app (kailangan ng root);
  at kapag patay na ang phone, patay din ang mic kaya hindi na ito makakarinig ng "on".
  Kaya ang "off" ay **lock + patay ang screen**.
* Kung may PIN / pattern / fingerprint ang phone, ang "on" ay bubukas ng screen at
  ipapakita ang PIN prompt. Hindi pinapayagan ng Android na laktawan ang PIN.
  Kung swipe lang o walang lock, diretso itong bubukas.
* Pagkatapos ng restart, kailangan munang i-unlock ang phone nang isang beses
  (patakaran ng Android); pagkatapos noon, kusa nang nakikinig ang app.
* Habang may tawag o ibang app na gumagamit ng mic, hindi ito nakakarinig;
  babalik ito pagkatapos.
