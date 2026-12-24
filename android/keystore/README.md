# مفتاح التوقيع بتاعك

مفتاح صاحب المشروع الأصلي مش موجود هنا عمدًا. اعمل مفتاحك:

```bash
keytool -genkeypair -v -keystore iqra-release.jks -alias iqra \
  -keyalg RSA -keysize 2048 -validity 10000
cp keystore.properties.example keystore.properties  # واملأ كلمات السر بتاعتك
```

`keystore.properties` والمفتاح نفسه ما يترفعوش على GitHub أبدًا (في .gitignore).
بعدها `./gradlew assembleRelease` هيوقّع v1+v2+v3. سجّل بصمة SHA-1 في Google
Cloud لدخول جوجل، وبصمة SHA-256 في `Integrity.kt` و`APP_CERT_SHA256` لو عايز
قفل التوقيع.
