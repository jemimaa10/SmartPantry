# SmartPantry AI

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

GOOGLE_CLIENT_ID=762807375345-q502eitkqku31lt465q3v6hav9p5cl1q.apps.googleusercontent.com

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
SMTP_FROM="SmartPantry AI <no-reply@example.com>"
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
   smartpantry.googleWebClientId=762807375345-q502eitkqku31lt465q3v6hav9p5cl1q.apps.googleusercontent.com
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

Dokumentasi endpoint API ada di [backend/API.md](backend/API.md).
