# Status Kerja v4.0

App Android (pakej `my.fhs.workstatus`) — UI dalam `app/src/main/assets/www`, native Java dalam `app/src/main/java`.
Tiada kebergantungan pihak ketiga (hanya Android SDK).

## Ciri baharu
1. **Database CSV Nextcloud** — semua rekod (task + mesyuarat) dalam `status_kerja.csv` di
   https://box.fhsbatwork.com.my/s/m5QKficRKte2ePg (share mesti *Allow upload and editing*).
   Data dari link lama (S3TtfL7jjxYDd9B) diimport automatik pada sync pertama.
2. **Claude API untuk emel** — Tetapan → CLAUDE API (kunci dari console.anthropic.com).
3. **Jejak mesyuarat dari emel** — IMAP (SSL 993) diimbas berkala; Claude ekstrak tarikh/masa/lokasi.
   Alternatif: Kongsi emel dari Gmail/Outlook → Status Kerja, atau + → Tampal emel.
   Peringatan popup + bunyi **1 hari** dan **5 jam** sebelum (juga atas skrin kunci).
4. **Dashboard & Projek dibahagi dua** — kiri: tugasan; kanan: mesyuarat.
5. **Tab Analisis** — KPI, aliran mingguan + ramalan, status, projek, beban lead, insights, laporan AI.

## Perubahan v5.0
- **Tab Emel**: peti masuk dikumpul oleh Claude (KPM, JPS-IFOS 2, FHSB.COM.MY, Lain-lain — boleh diubah).
- **Balas / emel baru**: taip sendiri atau beri arahan (taip/suara) dan Claude menulis draf; hantar melalui SMTP akaun sendiri, salinan ke folder Sent.
- **Banner FHSB** di footer setiap emel yang dihantar.
- **Arahan suara**: EMAIL, MEETING, REPLY EMAIL …, SEND EMAIL (hanya frasa tepat ini menghantar, dengan kiraan 5 saat).
- Buka dengan suara: "Hey Google, buka Status Kerja", tekan lama butang kuasa (pembantu digital), atau Mod dengar (kata pemicu, eksperimen).
- Data emel disimpan ke Box (statuskerja_emel.json + emel_<id>.html).

## Perubahan v4.2
- **Kemas kini automatik**: app semak GitHub Releases setiap 6 jam (dan bila dibuka), muat turun APK dan pasang terus atas versi sedia ada — **tanpa uninstall**, data kekal.
- CI: versionCode automatik (1000 + nombor binaan); binaan gagal jika kunci tetap tiada (elak APK yang memerlukan uninstall).

## Perubahan v4.1
- **Kalendar Android**: mesyuarat & task dipapar dalam app Kalendar telefon/tablet (kalendar khas "Status Kerja" atau akaun Google pilihan). Dikemas kini automatik; ketik acara untuk buka rekod dalam app.

## Perubahan v4.0
- **Projek** hanya memaparkan kerja belum selesai (In Progress / Lewat) dan mesyuarat akan datang.
- **Tab Siap** kini dua lajur seperti Projek: kiri task siap (Ikut Projek / Lead / Tarikh), kanan mesyuarat selesai.
- Lajur CSV yang tidak dikenali (cth. data update/gambar dari versi app lain) dikekalkan semasa sync.
- Paparan mesyuarat dua lajur: kiri butiran, kanan emel asal / screenshot.
- Jemputan kalendar (.ics) dalam emel: cipta, pinda dan batal mesyuarat secara automatik + agenda oleh Claude.

## Bina APK
- **GitHub Actions (automatik):** push ke GitHub → tab Actions → artifact / Releases `StatusKerja-v3.0.apk`.
  Untuk repo, simpan kunci sebagai secret: `KEYSTORE_B64` (= `base64 -w0 keystore/statuskerja.jks`) dan `KS_PASS`
  (kata laluan dalam `keystore/keystore.properties`).
- **Android Studio:** Open folder → Build → Build APK(s). Atau `./gradlew assembleRelease`.

## Penting
- Simpan `keystore/` dengan selamat. Semua versi akan datang mesti ditandatangan dengan kunci ini supaya boleh update tanpa uninstall.
- Versi lama (v2) ditandatangan dengan kunci berbeza → **uninstall v2 dahulu** sebelum pasang v3 (data selamat dalam CSV Nextcloud dan diimport semula).
