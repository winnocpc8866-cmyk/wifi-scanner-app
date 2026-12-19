# Smart WiFi Analyzer

Android অ্যাপ (Kotlin + Jetpack Compose) — Android Studio ছাড়াই GitHub Actions দিয়ে APK বিল্ড হয়।

## ফিচার
1. **Wi-Fi Scanner** — সব নেটওয়ার্ক, Channel, dBm, Signal Quality %, Band, Width, Security, Channel congestion
2. **Auto Gateway Ping** — Router Default Gateway অটো ডিটেক্ট, লাইভ ping, Packet Loss কাউন্ট
3. **Auto Ping** — 8.8.8.8, 1.1.1.1, facebook.com, youtube.com, WhatsApp, imo, TikTok + নিজের Custom টার্গেট যোগ করার অপশন
4. **Full Diagnosis Report** — সম্পূর্ণ রিপোর্ট ও Share / Copy বাটন

## APK বানানোর নিয়ম
1. এই রিপোতে কোড পুশ করুন (main branch)।
2. **Actions** ট্যাবে "Build APK" workflow অটো চলবে (বা "Run workflow" চাপুন)।
3. শেষ হলে **Releases** থেকে `SmartWifiAnalyzer.apk` ডাউনলোড করুন (অথবা Actions run → Artifacts)।
4. ফোনে ইনস্টল করুন (Unknown sources অনুমতি দিতে হতে পারে)।

## দরকারি অনুমতি
Location (Wi-Fi স্ক্যানের জন্য Android এটা চায়) এবং ফোনের Location/GPS চালু রাখতে হবে।
