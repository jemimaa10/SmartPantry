# Tastie

[![CI](https://github.com/jemimaa10/SmartPantry/actions/workflows/ci.yml/badge.svg)](https://github.com/jemimaa10/SmartPantry/actions/workflows/ci.yml)

Aplikasi Android untuk mengelola isi dapur: catat bahan, temukan resep dari bahan yang ada, dan dapat pengingat
sebelum bahan kedaluwarsa. Backend-nya REST API (Node.js, Express, Prisma, MySQL) di folder `backend`.

<p>
  <img src="docs/screenshots/intro-light.png" width="240" alt="Layar pengenalan, mode terang">
  <img src="docs/screenshots/intro-dark.png" width="240" alt="Layar pengenalan, mode gelap">
</p>

## Fitur

- **Pantry**: catat bahan beserta jumlah, kategori, dan tanggal kedaluwarsa (tiap tanggal disimpan sebagai batch
  sendiri). Tambah bahan lewat foto (dikenali AI) atau scan barcode. Pencarian tetap ketemu walau ada salah ketik.
- **Resep**: cari resep dari bahan yang dimiliki, buat resep dengan AI, simpan ke favorit dan koleksi, lalu masak
  dengan mode langkah demi langkah lengkap dengan timer. Setelah selesai, jumlah bahan di pantry ikut dikurangi.
- **Pelacak kedaluwarsa**: daftar bahan yang sudah atau hampir kedaluwarsa, notifikasi tiap pagi, dan widget home
  screen.
- **Rencana makan & belanja**: rencana menu mingguan, daftar belanja otomatis, bagikan daftar ke WhatsApp, dan
  pindahkan barang yang sudah dibeli ke pantry.
- **Akun**: daftar dengan email atau Google, reset dan ganti password, foto profil, serta preferensi diet dan alergi.
- **Tampilan**: Bahasa Indonesia atau Inggris, mode terang atau gelap (atau ikuti HP), ikon bertema di Android 13+,
  hapus dengan Urungkan, dan tetap bisa dibuka saat offline.

## 1. Siapkan database

Buka MySQL, lalu jalankan:

```sql
CREATE DATABASE smartpantry CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

## 2. Isi `backend/.env`

```powershell
cd backend
npm install
copy .env.example .env
```

Buka `backend/.env`, lalu isi seperti ini:

```env
NODE_ENV=development
PORT=4000
CORS_ORIGINS=http://localhost:3000
LOG_LEVEL=info

# Ganti USER, PASSWORD, dan port sesuai MySQL kamu (bawaan MySQL: 3306)
DATABASE_URL="mysql://USER:PASSWORD@127.0.0.1:3306/smartpantry"

# Isi dua string acak yang berbeda (cara membuatnya ada di bawah)
JWT_ACCESS_SECRET=
JWT_REFRESH_SECRET=
JWT_ACCESS_TTL_SECONDS=900
JWT_REFRESH_TTL_DAYS=30

GOOGLE_CLIENT_ID=1083339585650-ho2tbfucgjr97uk10058qp2o30v6mimk.apps.googleusercontent.com

# Key dari https://aistudio.google.com/apikey
GEMINI_API_KEY=
GEMINI_MODEL=gemini-3.8-flash
# Key dari https://spoonacular.com/food-api/console
SPOONACULAR_API_KEY=
THEMEALDB_API_KEY=1

# Boleh dikosongkan. Kode reset password akan muncul di terminal backend.
SMTP_HOST=
SMTP_PORT=587
SMTP_USER=
SMTP_PASS=
SMTP_FROM="Tastie <no-reply@example.com>"
```

Untuk membuat JWT secret, jalankan perintah ini dua kali. Hasil pertama untuk `JWT_ACCESS_SECRET`, hasil kedua untuk
`JWT_REFRESH_SECRET`:

```powershell
node -e "console.log(require('crypto').randomBytes(48).toString('hex'))"
```

## 3. Nyalakan backend

Masih di folder `backend`:

```powershell
npm run db:deploy
npm run db:seed
npm run dev
```

`db:deploy` dan `db:seed` cukup dijalankan sekali di awal. Setelah itu, setiap kali mau menyalakan backend cukup jalankan
`npm run dev`.

Cek di browser: <http://localhost:4000/health>. Jika semua `services` bernilai `true`, semua API key sudah benar.

Biarkan terminal ini tetap terbuka selama aplikasi dipakai.

## 4. Buka di Android Studio

1. Buka Android Studio, pilih **File > Open**, lalu pilih folder proyek ini (folder utama, bukan folder `app`).
2. Tunggu sampai Gradle Sync selesai. Android Studio otomatis membuat file `local.properties`.
3. Buka `local.properties` (ada di folder utama proyek), lalu tambahkan baris ini di bawahnya:

   ```properties
   smartpantry.googleWebClientId=1083339585650-ho2tbfucgjr97uk10058qp2o30v6mimk.apps.googleusercontent.com
   ```

4. Klik **File > Sync Project with Gradle Files**.

## 5. Jalankan di emulator

1. Buka **Device Manager** (ikon HP di sidebar kanan), klik **+ > Create Virtual Device**, pilih misalnya **Pixel 8**,
   lalu pilih system image versi terbaru (pilih yang ada tulisan **Google Play**, supaya login Google bisa dipakai).
2. Pilih emulator itu di menu perangkat di toolbar atas.
3. Pastikan backend dari langkah 3 masih berjalan.
4. Klik **Run ▶**.

Emulator langsung terhubung ke backend di laptop. Tidak perlu mengubah alamat apa pun.

## Catatan

**Pakai HP asli, bukan emulator?** HP dan laptop harus memakai Wi-Fi yang sama. Tambahkan IP laptop (cek dengan
`ipconfig`) ke `local.properties`, lalu Sync dan Run lagi:

```properties
smartpantry.apiBaseUrl=http://192.168.1.10:4000/
```

**Login Google gagal?** SHA-1 laptop kamu belum didaftarkan. Jalankan `.\gradlew.bat signingReport`, lalu kirim SHA-1
bagian `debug` ke pemilik proyek Google Cloud supaya didaftarkan. Login dengan email dan password tetap bisa dipakai
tanpa langkah ini.

## Deploy backend (HTTPS)

Build rilis aplikasi hanya bisa terhubung ke backend lewat HTTPS. Folder `backend` sudah punya `Dockerfile`, jadi bisa
di-deploy ke hosting yang mendukung Docker (misalnya Railway, Render, atau Fly.io) dan otomatis mendapat HTTPS.

1. Siapkan database MySQL di hosting tersebut.
2. Deploy folder `backend`, lalu isi environment variable seperti di `.env`, ditambah:

   ```env
   NODE_ENV=production
   TRUST_PROXY=1
   DATABASE_URL="mysql://USER:PASSWORD@HOST:3306/smartpantry"
   ```

   Saat production, `SMTP_*` wajib diisi supaya kode reset password bisa terkirim.
3. Migrasi database berjalan otomatis setiap container menyala. Isi katalog bahan sekali saja dengan `npm run db:seed`
   (lewat shell/console di hosting).
4. Cek `https://alamat-kamu/health`.

## Build rilis

Tambahkan ke `local.properties`:

```properties
smartpantry.releaseApiBaseUrl=https://alamat-kamu/
smartpantry.keystore=C:/path/ke/release.jks
smartpantry.keystorePassword=...
smartpantry.keyAlias=...
smartpantry.keyPassword=...
```

Lalu jalankan `.\gradlew.bat assembleRelease`. Tanpa baris `smartpantry.keystore`, APK rilis dibuat tanpa tanda tangan.
Build rilis memakai R8 (minify), jadi coba dulu APK-nya di HP sebelum dibagikan. Jangan lupa daftarkan SHA-1 keystore
rilis di Google Cloud supaya login Google tetap jalan.

## Tes

```powershell
cd backend; npm test; cd ..                  # tes backend (butuh database MySQL dari langkah 1)
.\gradlew.bat testDebugUnitTest            # tes unit Android
.\gradlew.bat connectedDebugAndroidTest    # tes UI, butuh emulator atau HP yang tersambung
```

Setiap push ke `main` juga menjalankan tes backend dan tes unit Android otomatis di GitHub Actions
(`.github/workflows/ci.yml`).

Dokumentasi endpoint API ada di [backend/API.md](backend/API.md).
