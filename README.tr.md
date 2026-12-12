<p align="center"><a href="README.md"><img alt="🇬🇧 READ IN ENGLISH → (Bu sayfayı İngilizce okuyun)" src="docs/assets/lang-read-en.svg" height="40"></a>&nbsp;&nbsp;<picture><source media="(prefers-color-scheme: dark)" srcset="docs/assets/lang-current-tr-dark.svg"><img alt="Türkçe (bu sayfa)" src="docs/assets/lang-current-tr-light.svg" height="40"></picture></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-tr-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/banner-tr-light.svg">
    <img alt="Dinle: çevrimdışı EPUB okuyucu ve sesli kitap oynatıcı. Gözlerinizle okuyun. Doğal, çevrimdışı seslerle dinleyin. İnternet gerekmez." src="docs/assets/banner-tr-light.svg" width="100%">
  </picture>
</p>

<p align="center">
  <a href="https://github.com/order-afk/Dinle/releases/latest"><img alt="Son sürüm" src="https://img.shields.io/github/v/release/order-afk/Dinle?style=flat&labelColor=383029&color=9A3F24&label=s%C3%BCr%C3%BCm"></a>
  <img alt="Android 8.0 ve üstü" src="https://img.shields.io/badge/Android-8.0%2B-4A6636?style=flat&labelColor=383029">
  <a href="LICENSE"><img alt="Lisans: GPL-3.0-or-later" src="https://img.shields.io/badge/lisans-GPL--3.0--or--later-6B5B4B?style=flat&labelColor=383029"></a>
  <img alt="INTERNET izni: yok" src="https://img.shields.io/badge/INTERNET%20izni-yok-4A6636?style=flat&labelColor=383029">
  <img alt="%100 çevrimdışı" src="https://img.shields.io/badge/%25100-%C3%A7evrimd%C4%B1%C5%9F%C4%B1-4A6636?style=flat&labelColor=383029">
</p>

<p align="center">
  <a href="https://github.com/order-afk/dinle/releases"><b>İndir</b></a>
  &nbsp;·&nbsp; <a href="#üç-adımda-başlayın">Başlarken</a>
  &nbsp;·&nbsp; <a href="#gizlilik-ve-izinler">Gizlilik</a>
  &nbsp;·&nbsp; <a href="#kaputun-altında">Kaputun altında</a>
</p>

---

## Bir dakikada

**Dinle**, adından da anlaşılacağı gibi, EPUB kitapları hem okumak hem de dinlemek için yapılmış ücretsiz bir Android
uygulamasıdır. Bir kitap açın ve herhangi bir e-okuyucudaki gibi okuyun ya da oynat düğmesine basın: doğal bir ses
kitabı yüksek sesle okurken, duyduğunuz cümle sayfada vurgulanır. Sesler doğrudan telefonunuzda çalışır; bu yüzden
her şey uçak modunda da çalışır, Türkçede de İngilizcede de.

> [!IMPORTANT]
> **İçinde kitap var mı? Ekranımı mı okuyor?** Hayır ve hayır.
> Dinle kitap içermez, kitap da satmaz. Kendi DRM'siz EPUB dosyalarınızı siz getirirsiniz; örneğin Project
> Gutenberg'deki ücretsiz klasikler. TalkBack gibi bir ekran okuyucu da değildir: yalnızca içinde açtığınız kitabı
> sesli okur.

<table>
  <tr>
    <th width="50%">Dinle nedir?</th>
    <th width="50%">Dinle ne değildir?</th>
  </tr>
  <tr>
    <td valign="top">
      ✅ sayfa ya da kaydırma düzeni, fontları ve temalarıyla bir EPUB okuyucu<br>
      ✅ sesleri telefonda çalışan bir sesli kitap oynatıcı<br>
      ✅ eşzamanlı: duyduğunuz cümle vurgulanır<br>
      ✅ özgür ve açık kaynak (GPL v3); reklam da hesap da yok<br>
      ✅ tasarımı gereği çevrimdışı: uygulamanın internet izni yok
    </td>
    <td valign="top">
      ❌ bir kitapçı ya da kitap aboneliği: içinde kitap yoktur<br>
      ❌ bir ekran okuyucu: başka uygulamaları ya da ekranınızı okumaz<br>
      ❌ bir bulut hizmeti: hiçbir şey yüklenmez, hiçbir şey eşitlenmez<br>
      ❌ bir DRM kırıcı: korumalı mağaza kitapları açılmaz<br>
      ❌ önceden kaydedilmiş bir sesli kitap: ses, siz dinlerken üretilir
    </td>
  </tr>
</table>

Bunu, Hemingway'in *Yaşlı Adam ve Deniz*'inin ruhuyla bir balık avı gibi düşünün: **Dinle oltadır, yemi siz
getirirsiniz, av da sizindir.**

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/metaphor-tr-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/metaphor-tr-light.svg">
    <img alt="Üç kart. Olta: Dinle, çevrimdışı nöral ses motoruna sahip bir EPUB okuyucu. Artı yem: DRM'siz EPUB'larınız ve bir kez içe aktarılan ses paketleri. Sonuç av: eşzamanlı okuma ve çok sesli dinlemeyle anlam. Dinle kitap içermez ve satmaz, ekran okuyucu da değildir." src="docs/assets/metaphor-tr-light.svg" width="100%">
  </picture>
</p>

## Ekran görüntüleri

<table align="center">
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/01-now.png" width="260" alt="Şimdi sekmesi: Hamlet için kalan süreyle Dinlemeye devam edin kartı, hedefe ulaşmış Bugün halkası ve Masanızda bölümü"><br><sub><b>Şimdi</b><br>Dinlemeye devam edin, günlük hedef, Masanızda</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/02-library.png" width="260" alt="Kitaplık sekmesi: durum filtreleri, Kitap ekle düğmesi ve mini oynatıcıyla kitap kapakları"><br><sub><b>Kitaplık</b><br>Kapaklar, durum ve raf filtreleri, mini oynatıcı</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/03-journal.png" width="260" alt="Günlük sekmesi: şu anki ve en uzun seri, dinleme ve okuma süresi, günlük hedef, Yer İmleri ve Alıntılar ile Aralık ayının etkinlik takvimi"><br><sub><b>Günlük</b><br>Seriler, dinleme ve okuma süresi, takvim</sub></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/04-reader-paper.png" width="260" alt="Kâğıt temasında okuyucu: Literata ile Frankenstein'dan bir bölüm, okunan cümle vurgulu, sayfa satırı ve dinleme çubuğu"><br><sub><b>Okuyucu · Kâğıt</b><br>Literata, vurgulanan cümle, sayfa kaydırıcısı</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/05-reader-black.png" width="260" alt="Siyah temada okuyucu: Dorian Gray'den bir bölüm, okunan cümle vurgulu, güneş düğmesi Otomatik konumunda olan parlaklık şeridi ve sayfa satırı"><br><sub><b>Okuyucu · Siyah</b><br>AMOLED siyahı, parlaklık şeridi, Otomatik güneş</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/06-contents.png" width="260" alt="Hamlet için İçindekiler paneli: oyunun açılıp kapanan içindekiler ağacı üzerinde Bölümler, Yer İmleri ve Alıntılar sekmeleri"><br><sub><b>İçindekiler</b><br>Bölümler, Yer İmleri, Alıntılar; açılır ağaç</sub></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/07-voice-cast.png" width="260" alt="Hamlet için ses kadrosu: Çok sesli, Tek ses ve Varsayılan seçenekleri, Konuşmacı adlarını okuma ayarı ve cinsiyet, yaş ve konuşma sayısı rozetleriyle her biri kendi sesine sahip karakterler"><br><sub><b>Ses kadrosu</b><br>Çok sesli: her karaktere ayrı bir ses</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/08-listening.png" width="260" alt="Dinleme paneli: Kalite ya da Eko, ses seçici, Çok sesli ya da Tek ses, 33 karakterlik ses kadrosu, hız ve uyku zamanlayıcısı"><br><sub><b>Dinleme</b><br>Kalite ya da Eko, sesler, hız, uyku zamanlayıcısı</sub></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/framed/09-quotes.png" width="260" alt="Yer İmleri ve Alıntılar: Frankenstein, Moby-Dick ve Hamlet'ten, her biri notlu ve kayıt tarihli alıntılar"><br><sub><b>Yer İmleri ve Alıntılar</b><br>Kaydedilen alıntılar ve kendi notlarınız</sub></td>
  </tr>
</table>

## Dinle'yi farklı kılan ne?

### Rahat okuma

- **Sayfa ya da kaydırma, tek sayfa satırı.** Sayfaları çevirin ya da tek uzun bir sütunda kaydırın. İkisi de altta
  aynı ince satırı paylaşır, `‹ 12 ───●─── 42 / 158`: atlamak için sürükleyin, bir sayfaya gitmek için sayaca
  dokunun, kaldığınız yere dönmek için `‹ 12`'ye dokunun.
- **On dört okuma fontu**; aralarında Literata, Merriweather, Atkinson Hyperlegible Next ve OpenDyslexic var.
  Bunlara kendi `.ttf` ya da `.otf` dosyalarınızı da ekleyebilirsiniz (her biri en fazla 15 MB). Yazı boyutu ve satır
  aralığı sizin elinizde.
- **Beş tema:** Otomatik, Kâğıt, Sepya, Gece ve OLED ekranlar için gerçek siyah olan Siyah.
- **Bir parlaklık güneşi.** Güneşe tek dokunuş, okuyucuyu otomatik ve elle ayarlanan parlaklık arasında geçirir;
  karanlıkta okumak için kaydırıcı %1'e kadar iner, açık ve koyu temalar kendi düzeylerini ayrı ayrı hatırlar. Dinle
  sistem ayarlarınızı değiştirmek için hiçbir zaman izin istemez.
- **Kitabın yapısını izleyen içindekiler**: açıp kapatabileceğiniz iç içe bölümler, Yer İmleri ve Alıntılar'ınızın
  hemen yanında.
- **Kitapta ara** ve istediğiniz sayfa numarası için *Sayfaya git*.

### Dinleme ve çok sesli kadro

> *"Olmak ya da olmamak, işte bütün mesele bu."*\
> — William Shakespeare, *Hamlet* (III. Perde, 1. Sahne)

*Hamlet*'i açın, Dinle onu sahneye koyabilir: her karakter kendi sesini alırken anlatıcı geri kalan her şeyi okur.
Dinle konuşanları kendisi bulur; bir oyunda satır başındaki karakter adlarından, bir romanda diyalogların etrafındaki
"dedi"lerden yola çıkar ve her karakteri cinsiyetine ve yaşına göre on sesten biriyle eşleştirir. Yönetmen yine
sizsiniz: istediğiniz sesi değiştirin, seçiminizi sabitleyin, aynı kişiye ait iki adı birleştirin; oyunlarda da
konuşan karakterin adının sesli okunmasını kapatın.

- **Kalite ya da Eko.** Kalite (Supertonic 3) en doğal sestir: Türkçe ve İngilizce konuşan on ses. Eko (Piper) daha
  hafiftir, daha az pil harcar ve telefonu serin tutar. Çok sesli kadro Kalite ister; Eko tek sesle okur.
- **Sesler arasında yeniden yükleme yok.** Yeni bir konuşmacı, yüklü olan aynı modelin yalnızca başka bir sesidir;
  böylece kadro, hiçbir şey yeniden yüklenmeden satırdan satıra değişir.
- **Uyku zamanlayıcısı** 5 ile 60 dakika arasında, sesi yavaşça kısarak ya da bölüm sonunda.
- **Bluetooth ve kilit ekranı.** Kulaklığınızdan, bildirimden ya da kilit ekranından oynatın, duraklatın, atlayın;
  ileri ve geri düğmeleri cümle cümle ilerler.
- **Telaffuz sözlüğü.** Sese bir adı bir kez öğretin; tüm kitaplar için ya da yalnızca birisi için. Başlangıç
  paketleri, yaygın Türkçe ve İngilizce kısaltmaları açık açık okur.

### Okurken dinleyin, kulaktan öğrenin

> *"Bu insanların, deneyimlerini ve duygularını birbirlerine anlamlı seslerle aktarmanın bir yolunu bildiklerini
> fark ettim."*\
> — Mary Shelley, *Frankenstein* (12. Bölüm; serbest çeviri)

Shelley'nin yaratığı dili, bir kulübenin duvarının ardına saklanıp dinleyerek öğrenir. Bir metni sayfada izlerken
duymak, öğrenmenin en eski yollarından biridir ve Dinle tam da bunun için yapıldı.

- **Vurgu kulağınızı izler.** Vurgulanan cümle, onu gerçekten duyduğunuz anda ilerler; Bluetooth gecikmesi de hesaba
  katılır. Böylece gözünüz ve kulağınız hep birlikte kalır.
- **Herhangi bir cümleye dokunun**, oradan dinlemeye başlayın. Sayfayı kaydırıp uzaklaşırsanız *Sese dön* sizi geri
  getirir.
- **Hızı siz belirleyin.** Öğrendiğiniz bir dil için sesi 0.8×'e yavaşlatın ya da 1.5×'e hızlandırın.
- **Türkçe ve İngilizce**; sayılar, Romen rakamları ve kısaltmalar özenle okunur, üstüne kendi telaffuz kurallarınız
  eklenir.
- **Öğrendiklerinizi saklayın.** Bir cümleye uzun basıp alıntı olarak kaydedin ve not ekleyin: okudukça büyüyen bir
  kelime listesi.

### Kitaplığınız, tamamen sizin

> *"Bir kez okumayı öğrendiğinde, sonsuza dek özgürsün."*\
> — Frederick Douglass'a atfedilir

Sahip olduğunuz bir kitap sizin kalmalı; sayfa kenarlarına yazdığınız her şey de.

- **İnternet yok, hesap yok, reklam yok, takip yok.** Uygulama çevrimiçi olamaz: buna izni yoktur.
- **Özgür yazılım (GPL v3).** Kodu okuyabilir, değiştirebilir ve paylaşabilirsiniz.
- **Gerçek bir kitaplık.** Kapak ya da sırt görünümü, *Okunuyor*, *Sırada* ve *Bitti* filtreleri ve kendi
  raflarınız.
- **Günlük**: okuma ve dinleme dakikalarınız, günlük hedefiniz ve hoşgörülü bir seri.
- **Yer İmleri ve Alıntılar**, notlarıyla birlikte; dilediğiniz zaman düz metin ya da Markdown olarak dışa aktarılır.
- **Elinizde tuttuğunuz yedekler.** Tek bir `.dinle.json` dosyası ya da EPUB'larınızı da taşıyan bir `.dinle.zip`,
  nereye isterseniz oraya kaydedilir. Geri yükleme, telefondakilerle birleştirir ve hiçbir şeyi silmez. Android'in
  kendi bulut yedeklemesi kapalıdır.

## Üç adımda başlayın

1. **Dinle'yi kurun.** [Sürümler sayfasından](https://github.com/order-afk/dinle/releases) `.apk` dosyasını ve onun
   `.sha256` dosyasını indirin. İndirdiğinizi `sha256sum -c *.apk.sha256` ile denetleyin (`OK` yazmalı), sonra APK'yı
   telefonunuzda açın. Dinle, 64 bit ARM işlemcili (arm64-v8a) ve Android 8.0 ya da üstü bir telefon ister; APK
   yaklaşık 38 MB'tır.
2. **Bir kez ses ekleyin.** Dinle'de **Ayarlar → Ses paketlerini yönet → İndirme sayfasını aç** yolunu izleyin.
   Tarayıcınızda [sherpa-onnx ses modelleri](https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models) sayfası
   açılır. Şunları indirin:
   - **Kalite:** `sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2` (Türkçe ve İngilizce, on ses) ve/veya
   - **Eko:** `vits-piper-tr_TR-fettah-medium.tar.bz2` (Türkçe) gibi bir Piper sesi ya da bir `vits-piper-en_*`
     sesi (İngilizce).

   Dinle'ye dönüp **Ses ekle**'ye dokunun ve dosyayı seçin. İnternet gerektiren tek adım budur ve çevrimiçi olan
   Dinle değil, tarayıcınızdır.
3. **Bir kitap açın.** **Kitap ekle**'ye dokunun ve herhangi bir DRM'siz EPUB seçin. Başlamak için ücretsiz ve yasal
   adresler: [Project Gutenberg](https://www.gutenberg.org), [Standard Ebooks](https://standardebooks.org) ve metinleri
   EPUB olarak indirilebilen [Vikikaynak](https://tr.wikisource.org). Sonra oynat düğmesine basın.

## Gizlilik ve izinler

Dinle, unutulabilecek bir ayar sayesinde değil, yapısı gereği çevrimdışıdır. Kapatılacak bir ağ kodu yoktur:
uygulama `INTERNET` iznini bildirmez, Media3'ün `ACCESS_NETWORK_STATE` izni de bilerek kaldırılmıştır. İstediği
izinler yalnızca şu dördüdür:

| İzin | Dinle neden ister? |
|---|---|
| `FOREGROUND_SERVICE` | Ekran kapalıyken oynatmayı bir medya hizmeti olarak sürdürür. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Android 14 ve üstünün bu medya hizmeti için istediği hizmet türüdür. |
| `WAKE_LOCK` | Yalnızca oynatma, arabelleğe alma ya da hazırlık sırasında tutulan kısmi bir uyanık kalma kilidi; bir cümle yarıda kesilmesin diye. |
| `POST_NOTIFICATIONS` | Denetimleriyle birlikte oynatma bildirimi (Android 13 ve üstü önce size sorar). |

İstemedikleri: `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`,
`MANAGE_EXTERNAL_STORAGE` ve `WRITE_SETTINGS`. Kitaplar, sesler, fontlar ve yedekler sistemin dosya seçicisinden
(Storage Access Framework) geçer; böylece Dinle yalnızca sizin seçtiğiniz dosyayı görür. Android'in bulut yedeklemesi
kapalıdır (`allowBackup="false"`): yedek, yalnızca siz aldığınızda vardır.

Yayın derlemesinde ayrıca `app.dinle.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` görünür; bunu AndroidX uygulamanın
kendisi için tanımlar. Yalnızca uygulama içi yayınları korur ve hiçbir yetki vermez.

Gizlilik politikasının tamamı [`PRIVACY.md`](PRIVACY.md) dosyasındadır (İngilizce).

## Kaputun altında

*Geliştiriciler ve meraklılar için.*

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/architecture-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/architecture-light.svg">
    <img alt="Dinle'nin mimarisi. EPUB'larınız, ses paketleriniz, fontlarınız ve yedekleriniz Android'in dosya seçicisinden gelir. Uygulama korumalı alanında :core metin hattı çevrimdışı nöral TTS'yi besler (Supertonic 3 Kalite ve Piper Eko ile EngineManager, ResourceGovernor'ın hız ayarıyla); o da oynatmayı besler (PlaybackEngine'den AudioTrack'e, eşzamanlı vurgu, medya oturumu, uyku zamanlayıcısı). Veriler filesDir, DataStore ve Room v5'te durur. İnternet dışarıdadır: uygulamanın INTERNET izni yoktur." src="docs/assets/architecture-light.svg" width="100%">
  </picture>
</p>

Kod iki modüle ayrılır:

- **`:core`**, JVM üzerinde düz Kotlin'dir ve hiç `android.*` kodu içermez. EPUB'un XHTML'inden metni çıkarır
  (`XhtmlBlockExtractor`), temizler ve cümlelere böler (`TextCleaner`, `Segmenter`), konuşmaya hazırlar
  (`SpeechNormalizer`: kısaltmalar, Türkçe sayılar, Romen rakamları, noktalı ve noktasız I), kurallarınızı uygular
  (`PronunciationReplacer`) ve kimin konuştuğunu bulur (`BookCastAnalyzer`, `VoiceCastAssigner`). Normalleştirme
  yalnızca ayrı bir `speakText` yazar; böylece sayfadaki metin ve kayıtlı her konum yerinde kalır. Yedek biçimi de
  (`BackupJson`, birleştirme kuralları, arşiv denetimleri) burada durur.
- **`:app`**, Android'e ait her şeydir: Jetpack Compose ve Material 3, Room ve DataStore, tek bir `EngineManager`
  arkasında sherpa-onnx ve Dinle'nin kendi hattıyla beslenip bir Media3 oturumuyla sunulan bir `AudioTrack`. Oynatmanın
  sahibi tek bir aktördür, `PlaybackEngine`; atlama, hız ve ses değişiklikleri aynı yeniden başlatma yolundan geçer.

| v1.5.1 için denetlendi | |
|---|---|
| Sürüm | 1.5.1 (sürüm kodu 8) |
| Android | minSdk 26 (Android 8.0) · targetSdk 36 · compileSdk 37.1 |
| ABI · APK boyutu | arm64-v8a · yaklaşık 38 MB (yayın derlemesi, R8 açık) |
| Veritabanı | Room, şema sürümü 5 (ses kadrolarını ekler) |
| Metin hattı | `TEXT_PIPELINE_VERSION` 1 |
| Birim testleri | 1.273 test geçiyor: `:core` içinde 436, `:app` içinde 837 |
| Lint | 0 hata |
| Yerel kütüphaneler | 16 KB sayfa hizalı (`zipalign -c -P 16`) |
| Konuşma altyapısı | sherpa-onnx 2.0.3 ve piper-phonemize 1.6.1, depoya eklenmiş AAR'lar |
| Ağ izinleri | yok |

Tasarımın tamamı [`docs/PLAN.md`](docs/PLAN.md) dosyasında, her sürümün belirtimi [`docs/specs/`](docs/specs/)
klasöründedir.

<details>
<summary><b>Kalite ve Eko, yan yana</b></summary>

| | **Kalite** | **Eko** |
|---|---|---|
| Model | Supertonic 3 (int8, sherpa-onnx paketi) | Piper (VITS) |
| Örnekleme hızı | 44,1 kHz | 22,05 kHz |
| Sesler | Türkçe ve İngilizce konuşan tek bir modelde 10 ses | dil başına bir model, örneğin `tr_TR-fettah-medium` |
| Çok sesli kadro | evet | hayır, tek ses |
| İş parçacıkları | 2, motor yüklü kaldıkça sabit | 1, arka plan önceliğinde |
| Referans telefonda hız | RTF 0,37–0,49 (gerçek zamandan 2,0–2,7 kat hızlı) | daha hafif; cihaz ölçümü yayımlanmadı |
| Önden okuma arabelleği | 20–60 sn | 8–20 sn |
| Ağırlık lisansı | BigScience OpenRAIL-M | sesin kendi `MODEL_CARD` dosyası |

RTF (gerçek zaman katsayısı), sentez süresinin ses süresine bölümüdür; 1'in altı, sesin sizden önde gittiği
anlamına gelir. İki motor da sherpa-onnx ve içindeki ONNX Runtime üzerinden çalışır. `EngineManager` bellekte aynı anda
tek bir motor tutar ve her çıkarım çağrısını tek bir ayrılmış iş parçacığında çalıştırır. Kalite ile Eko arasında
geçmek öbür motoru yükler; konuşmacıyı ya da kalite adımlarını değiştirmek hiçbir zaman yüklemez.

</details>

<details>
<summary><b>Sesi kötüleştirmeden serin kalmak: ResourceGovernor</b></summary>

Önden okuma arabelleği, ısı bütçesidir. `ResourceGovernor` saate değil bu arabelleğe bakar: telefon ısındığında
sentezi yavaşlatır (en az 30 sn arabellekte varken cümleler arasında dinlenir); bunu duymazsınız. Akış adımlarını
(5 → 4 → 3) ancak arabellek gerçekten tükenmek üzereyken azaltır ve adım değiştirmek modeli hiçbir zaman yeniden
yüklemez. Sistem 30 sn boyunca kritik ısı durumu bildirirse ve bir Eko sesi kuruluysa, Dinle bir sonraki cümlede
Eko'ya geçebilir (*Isınınca Eko'ya geç*); kendiliğinden geri dönmez. İsteğe bağlı ayrı bir ayar da pil tasarrufunda,
pil %20'nin altındayken ya da telefon ılıkken kaliteyi düşürür.

</details>

<details>
<summary><b>Yedekleme ve geri yükleme, ayrıntılı</b></summary>

*Ayarlar → Genel → Yedekleme ve geri yükleme.*

- **`.dinle.json`** (varsayılan): kitaplık bilgileri, okuma konumları, raflar ve durumlar, Günlük, yer imleri ve
  alıntılar, telaffuz kuralları, ses kadrosu seçimleri (sabitlemeler ve birleştirmeler) ve tercihler. Kitaplar EPUB
  dosyalarının SHA-256 özetiyle tanınır; böylece bir yedek telefonlar arasında taşınabilir.
- **`.dinle.zip`** (isteğe bağlı, *EPUB dosyalarını da ekle*): aynısı, artı EPUB dosyaları. Ses paketleri hiçbir zaman
  eklenmez.
- **Geri yükleme birleştirir, hiçbir şeyi silmez.** Bir şey yazılmadan önce, dosyanın ne içerdiğini gösteren bir
  önizleme görürsünüz. Her kayıt türünde yeni olan kopya kazanır ve yinelenenler tanınır; birleştirmenin tamamı tek
  bir veritabanı işlemidir ve herhangi bir hatada bütünüyle geri alınır. `.dinle.zip` içindeki EPUB'lar özetleriyle
  karşılaştırılır ve ancak bu işlem tamamlandıktan sonra yerlerine taşınır.
- **EPUB bekleniyor.** Yeni bir telefonda bir `.dinle.json` geri yükleyin: her kitap, kayıtlı ilerlemesi ve bir *EPUB
  bekleniyor* rozetiyle görünür. Aynı dosyayı eklediğinizde Dinle onu özetinden tanır: konum, raflar, yer imleri ve
  kitap kuralları geri gelir.

</details>

<details>
<summary><b>Derleme ve test</b></summary>

JDK 17 ya da üstü (21 ile denendi), `android-37.1` platformu ve `36.1.0` build-tools içeren Android SDK gerekir; NDK
gerekmez: yerel kod, `app/libs/` içindeki AAR'larda hazır derlenmiş olarak gelir. Gradle'a SDK'yı `ANDROID_HOME` ile
ya da `sdk.dir=/path/to/android-sdk` satırını içeren bir `local.properties` dosyasıyla gösterin. Bağımlılık sürümleri
`gradle/libs.versions.toml` içinde sabitlenmiştir; aynı commit, aynı uygulamayı derler.

```bash
# Birim testleri: toplam 1.273; :core içinde 436, :app içinde 837
./gradlew :core:test :app:testDebugUnitTest

# Lint
./gradlew :app:lintDebug

# Temiz bir yayın derlemesi (R8 açık)
./gradlew :app:clean :app:assembleRelease -Pksp.incremental=false
```

Cihaz testleri (Room geçişleri, DAO'lar, geri yükleme geri alımı) bir emülatör ya da telefon ister:
`./gradlew :app:connectedDebugAndroidTest`. Anahtar depoları (`*.jks`, `*.keystore`) ve `local.properties` git
tarafından yok sayılır; bunları asla commit etmeyin.

README'deki görseller koddan üretilir. [`docs/assets/`](docs/assets/) içindeki SVG'leri
[`scripts/readme_svgs/build.py`](scripts/readme_svgs/build.py) yazar (`python3 scripts/readme_svgs/build.py`; metinleri
SVG'lerde değil, betiğin modüllerinde düzenleyin); ekran görüntülerini de
[`scripts/frame_screenshots.py`](scripts/frame_screenshots.py) çerçeveler (bkz.
[`docs/screenshots/README.md`](docs/screenshots/README.md)).

</details>

<details>
<summary><b>Bir sürümü doğrulayın</b></summary>

Her sürüm, APK'yı bir `.sha256` dosyasıyla birlikte yayımlar. İkisi aynı klasördeyken:

```bash
sha256sum -c *.apk.sha256
```

APK'nın adını ve ardından `OK` yazmalıdır. Kendi derlediğiniz bir APK'yı, sürümlerin denetlendiği gibi denetlemek
için:

```bash
APK=app/build/outputs/apk/release/app-release-unsigned.apk
BT=$ANDROID_HOME/build-tools/36.1.0

# Yerel kütüphanelerin 16 KB sayfa hizalaması
$BT/zipalign -c -P 16 -v 4 "$APK"

# Tam olarak FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK, WAKE_LOCK, POST_NOTIFICATIONS beklenir
# (artı AndroidX'ten app.dinle.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION)
$BT/aapt2 dump permissions "$APK"

# Kurmadan önce kendi anahtarınızla imzalayın
$BT/apksigner sign --ks your-release-key.jks --out dinle.apk "$APK"
```

</details>

<details>
<summary><b>Emeği geçenler ve lisanslar</b></summary>

Dinle, başkalarının emeği üzerinde durur:

- k2-fsa'nın [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) kütüphanesi (Apache-2.0), içinde Microsoft'un
  [ONNX Runtime](https://github.com/microsoft/onnxruntime)'ı ile (MIT).
- Piper seslerinin arkasındaki fonem dönüştürücü [piper-phonemize](https://github.com/csukuangfj/piper-phonemize) ve
  [espeak-ng](https://github.com/espeak-ng/espeak-ng) (GPL-3.0).
- SIL Open Font License 1.1 altındaki okuma fontları: [Literata](https://github.com/googlefonts/literata),
  Merriweather, Source Serif 4, Lora, Source Sans 3, PT Sans, Noto Sans, Atkinson Hyperlegible Next, OpenDyslexic,
  Roboto Mono, Source Code Pro, Alice ve Comfortaa. Roboto telefonun kendi sistem fontudur; Dinle onun bir kopyasını
  içermez.
- Google'ın Material Icons'ı (Apache-2.0); bir alt kümesi Android vektör çizimleri olarak yeniden çizildi.
- AndroidX, Jetpack Compose, Media3, Room, DataStore, Kotlin ve kotlinx.coroutines (Apache-2.0); jsoup (MIT); Apache
  Commons Compress (Apache-2.0).

Tam sürümler, kaynaklar ve sağlama toplamları [`app/src/main/assets/licenses.md`](app/src/main/assets/licenses.md)
dosyasındadır; uygulama bunu **Ayarlar → Lisanslar** altında da gösterir.

**Sesler Dinle'nin parçası değildir** ve onun lisansı kapsamında değildir. Supertonic 3 (Supertone Inc.), BigScience
OpenRAIL-M lisansı altındadır; bu lisans gerçek kişilerin taklit edilmesini yasaklar ve makineyle üretilmiş konuşmayı
paylaştığınızda bunu belirtmenizi ister. Her Piper sesi, veri kümesinin lisansını kendi `MODEL_CARD` dosyasında
taşır: `tr_TR-fettah-medium` CC0'dır, buna karşılık örneğin `tr_TR-dfki-medium` yalnızca ticari olmayan kullanım
içindir.

</details>

## Lisans

Telif hakkı © Dinle katkıcıları. Dinle özgür yazılımdır: Özgür Yazılım Vakfı'nın yayımladığı GNU Genel Kamu
Lisansı'nın 3. sürümü ya da (dilerseniz) daha sonraki herhangi bir sürümünün koşulları altında yeniden dağıtabilir
ve/veya değiştirebilirsiniz. Hiçbir garanti olmadan sunulur; tam metin için [`LICENSE`](LICENSE) dosyasına bakın.
