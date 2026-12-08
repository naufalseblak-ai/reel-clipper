# ReelClipper — Potong Video Jadi Klip Reels

Aplikasi Android gratis untuk memotong video panjang menjadi klip-klip pendek
vertikal 9:16 siap upload ke Reels / Facebook Pro.

> **100% gratis, tanpa API key, semua diproses di HP, bisa offline.**
> Tidak ada server, tidak ada akun, tidak ada login, tidak ada biaya.
> Semua analisis dan export berjalan on-device di HP kamu.

## Fitur

### 1. Trim manual
- Pilih video dari galeri
- Preview video di dalam aplikasi
- Geser slider untuk menentukan awal dan akhir klip
- Pilihan durasi: 15 detik, 30 detik, atau bebas (custom)
- Export vertikal 9:16 (crop tengah otomatis), tersimpan di `Movies/ReelClipper`
- Bagikan langsung ke Facebook / Reels

### 2. Bagi jadi klip (split otomatis)
- Pilih rentang video, lalu bagi otomatis menjadi beberapa klip 15 atau 30 detik
- Semua klip di-export satu per satu dan muncul di daftar hasil

### 3. Cari Klip Viral (seperti Opus Clip, tapi gratis)
Sebelum mencari, user **wajib pilih dulu kategorinya**. Tombol
**"Cari Klip Viral"** baru aktif setelah kategori dipilih, lalu aplikasi
menganalisis video panjang kamu dan menampilkan **top 5 kandidat klip
15–30 detik** dengan skor 0–100 dan alasan skornya.
Setiap kandidat bisa di-Preview dan di-Export. Semua mode kategori ini
tetap **100% gratis, tanpa API key, on-device** — tidak ada server, tidak
ada panggilan ke AI berbayar.

#### Mode kategori — sinyal viral beda per kategori
Ide ini dari najih (diolah, bukan ditelan mentah-mentah): satu skor untuk
semua video sering meleset, karena yang bikin humor viral beda dengan yang
bikin video serius viral.

**Humor — tawa dulu, lalu mundur cari setup**
- Cari dulu puncak tawa / lonjakan volume sebagai punchline.
- Lalu mundur 8-15 detik dan analisis percakapan sebelumnya untuk
  menemukan awalan / setup ceritanya.
- Klip mulai dari setup, berakhir 2-3 detik setelah tawa. **Jangan mulai
  klip dari tawanya saja** — kalau tidak, penonton tidak mengerti lucunya
  di mana.
- Bobot skor: 45% kencangnya tawa, 30% kepadatan percakapan setup,
  15% gerakan, 10% hook di awal setup (kalau transkrip tersedia;
  kalau tidak, 50% tawa / 33% setup / 17% gerakan).
- Kalau tidak ada puncak tawa yang jelas, fallback ke skor jendela biasa
  dengan bobot humor, supaya tidak pulang dengan tangan kosong.

**Serius / Edukasi — kata kunci + bagian daging**
- User memasukkan 3-5 kata kunci dulu, dipisah koma,
  contoh: `cara, tips, rahasia`.
- Dicari segmen "daging" di mana kata kunci paling padat dan diikuti
  penjelasan. Volume ramai saja tidak cukup untuk menang di kategori ini.
- Bobot skor (kalau transkrip tersedia): 45% kepadatan kata kunci,
  30% kepadatan bicara, 10% volume, 10% gerakan, 5% hook.
- Kalau transkrip tidak tersedia, kata kunci tidak bisa dinilai — skor
  fallback ke 45% kepadatan bicara / 30% volume / 20% gerakan, dan
  alasannya ditulis jujur: "Transkrip tidak tersedia, dipakai kepadatan
  bicara". Kata kunci yang ketemu ditampilkan di kartu kandidat.

**Otomatis / Umum — skor lama**
- Kalau user tidak mau mikir kategori, pakai skor lama:
  40% lonjakan volume / 30% kepadatan bicara / 20% gerakan / 10% hook.

#### Cara kerja pencari viral (semua on-device)
1. **Analisis audio** — `MediaExtractor` + `MediaCodec` mendekode audio dan
   menghitung energi/RMS tiap 0,5 detik. Dicari lonjakan volume (ketawa,
   teriakan, reaksi kaget) dan jeda sunyi dipakai sebagai batas segmen supaya
   potongan tidak memotong kata di tengah. Untuk Humor, jeda sunyi tidak
   boleh memotong setup: awal klip tidak boleh maju lebih dari 5 detik
   sebelum puncak tawa.
2. **Kepadatan bicara** — bagian yang terus ngomong (tanpa jeda kosong) dinilai
   lebih tinggi daripada bagian yang banyak diam.
3. **Analisis visual** — `MediaMetadataRetriever` mengambil 1 frame per detik
   dan menghitung perbedaan antar frame. Bagian yang banyak gerakan dan
   pergantian scene dinilai lebih tinggi daripada frame yang diam.
4. **Transkrip (opsional, best-effort)** — `SpeechRecognizer` Android bahasa
   Indonesia, sambil memutar audio video. Kalau tersedia, kata hook di awal
   klip menambah skor: "ternyata", "jangan", "rahasia", "viral", "lucu",
   "parah", "gila", "jangan skip", "tunggu sampai akhir", pertanyaan di awal,
   dll. Untuk Serius, transkrip yang sama dipakai untuk menghitung
   kepadatan kata kunci user (`KeywordScorer`).
5. **Skor gabungan (ViralScore 0–100)** per segmen 15–30 detik, dengan
   bobot yang beda per kategori seperti di atas.

   Kalau transkrip tidak tersedia, skor tetap jalan dengan fallback penuh ke
   audio + visual. **Transkrip bukan syarat wajib — analisis tidak
   pernah gagal hanya karena tidak ada transkrip.**

Alasan skor ditampilkan dalam bahasa Indonesia yang sederhana, contoh:
"Suara paling ramai di sini", "Terus ngomong, hampir tanpa jeda",
"Banyak gerakan, tidak diam", "Hook kuat di awal".

#### Batasan yang jujur
- Ini **bukan** Opus Clip. Opus Clip penuh memakai server dan model AI besar
  berbayar untuk memahami isi video. ReelClipper memakai sinyal gratis
  on-device (volume, kepadatan bicara, gerakan, kata hook) — hasilnya adalah
  *kandidat* terbaik menurut sinyal tersebut, bukan jaminan viral.
- Transkrip memakai `SpeechRecognizer` bawaan Android: kualitasnya tergantung
  HP dan paket bahasa yang terinstal. Di sebagian HP, pengenalan suara butuh
  internet dan mungkin kurang akurat untuk bahasa Indonesia. Kalau gagal,
  aplikasi otomatis fallback ke audio + visual.
- Analisis video yang sangat panjang (di atas 5 menit) melewati langkah
  transkrip dan hanya memakai audio + visual, supaya prosesnya tidak terlalu
  lama.
- Export memakai Media3 Transformer (gratis, bawaan ekosistem Android).
  Tidak ada FFmpeg binary dan tidak ada library berbayar.

## v2 — YouTube, rasio, watermark, subtitle (baru)

- **YouTube ala Opus Clip (tanpa download video utuh):** tempel link di Home →
  app ambil info video (judul, durasi, pilihan kualitas) tanpa download →
  pilih kualitas → app download HANYA trek audio (kecil, untuk analisis) →
  cari klip viral dari audio itu → saat export, Transformer membaca stream
  progresif dan hanya mengambil byte rentang klip (HTTP Range + clipping).
  Video YouTube TIDAK PERNAH diunduh utuh. Pakai NewPipeExtractor
  (open-source, tanpa API key) via JitPack.
- **Rasio output:** 9:16 (default, Reels) atau 16:9, dipilih di Editor. Crop
  menyesuaikan dua arah (potong kiri-kanan atau atas-bawah).
- **Watermark:** Mati / Tulisan / Logo / Tulisan+Logo. Tulisan: ketik teks,
  pilih font bawaan dan warna; Logo: pilih gambar dari galeri. Posisi:
  kanan atas / kanan bawah. Dibakar ke video saat export (Media3 Overlay).
- **Subtitle otomatis (Gemini):** masukkan API key Google AI Studio (gratis)
  di Pengaturan — key tersimpan terenkripsi HANYA di HP (EncryptedShared-
  Preferences), tidak pernah di-hardcode/commit. Tombol "Buat Subtitle"
  di Editor mengirim potongan audio klip ke Gemini dan meminta SRT Bahasa
  Indonesia, lalu subtitle dibakar ke video saat export. Gaya subtitle
  (font, warna, ukuran, posisi) bisa dipilih. Tanpa key, fitur ini nonaktif
  tapi aplikasi tetap jalan normal.
- **Pencari klip viral tetap 100% on-device** (mode Humor / Serius / Otomatis),
  tanpa API key. Untuk sumber YouTube, analisis memakai audio saja.

## Teknologi
- Kotlin + Jetpack Compose
- Media3 ExoPlayer (preview) dan Media3 Transformer (trim/export)
- `MediaExtractor` / `MediaCodec` (analisis audio)
- `MediaMetadataRetriever` (analisis visual)
- `SpeechRecognizer` (transkrip opsional, bahasa Indonesia)
- NewPipeExtractor + OkHttp (info & audio YouTube, tanpa API key)
- Gemini API via OkHttp (subtitle, butuh API key milik user)
- minSdk 26, targetSdk 34, tanpa dependensi berbayar

## Cara build
1. Buka project ini di Android Studio (Giraffe atau lebih baru).
2. Sync Gradle, lalu Run di HP / emulator.
3. Atau lewat GitHub Actions: workflow `.github/workflows/android.yml`
   otomatis build debug APK setiap push ke `main`. APK bisa diunduh di tab
   Actions → Artifacts (`reelclipper-debug-apk`).

Catatan: repo ini tidak menyertakan `gradle-wrapper.jar` (file binary).
Di CI, Gradle disediakan oleh `gradle/actions/setup-gradle`, jadi workflow
menjalankan perintah `gradle` langsung, bukan `./gradlew`.

## Izin yang dipakai
- `READ_MEDIA_VIDEO` — memilih video dari galeri
- `RECORD_AUDIO` — hanya dipakai saat proses transkrip (SpeechRecognizer
  mendengarkan audio video yang sedang diputar); tidak ada rekaman yang
  disimpan atau dikirim ke mana pun
- `INTERNET` — info & audio YouTube (NewPipeExtractor/OkHttp) dan subtitle
  Gemini; pencari klip viral tetap bekerja offline untuk video galeri

## Lisensi
MIT — bebas dipakai dan diubah.
