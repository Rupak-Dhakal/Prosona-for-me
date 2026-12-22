"""The standard probe corpus: what every book language is made to say.

Each language has four probes (Arabic five). `text` is what a book would print; it goes through the app's own pipeline
before it is spoken. `same` lists forms that mean the same to a listener, written form first: a transcript may say
"1923" or "nineteen twenty-three", and neither is an error. `must` names the groups that have to be heard at all, so a
swallowed number fails even in a sentence long enough to hide it in the error rate. `sentences` is the number of segments
the app has to split a probe into; each boundary carries a planned pause.
"""

from __future__ import annotations

from dataclasses import dataclass, field


@dataclass(frozen=True)
class Probe:
    lang: str
    id: str
    text: str
    same: tuple[tuple[str, ...], ...] = ()
    must: tuple[str, ...] = ()
    sentences: int = 1


def _n(*groups: str) -> tuple[tuple[str, ...], ...]:
    return tuple(tuple(g.split("|")) for g in groups)


# The groups also hold what Whisper writes for the very same sounds: "40 y 5" for "cuarenta y cinco", "51923" for
# "năm 1923" ("năm" is both "year" and "five").
# lang: (numbers text, number groups), (abbreviation text, groups, sentences), punctuation (3 sentences), long
_ROWS: dict[str, tuple] = {
    "en": (("The library opened in 1923 and has 45 rooms and 300 chairs.",
            "1923|nineteen twenty-three|nineteen hundred and twenty-three", "45|forty-five", "300|three hundred"),
           ("Dr. Smith and Mrs. Brown met near the old bridge.", ["dr|doctor", "mrs|missus|misses"], 1),
           "Did you hear the rain last night? Yes, it was wonderful! Now the garden is green, and the air is fresh.",
           "When the train finally reached the small station by the sea, the travellers picked up their bags, thanked the driver and walked slowly towards the bright lights of the harbour, where dinner was waiting."),
    "tr": (("Kütüphane 1923 yılında açıldı ve 45 odası ile 300 sandalyesi var.",
            "1923|bin dokuz yüz yirmi üç", "45|kırk beş", "300|üç yüz"),
           ("Dr. Kaya ile Prof. Demir eski köprünün yanında buluştu.", ["dr|doktor", "prof|profesör"], 1),
           "Dün gece yağmuru duydun mu? Evet, gerçekten harikaydı! Şimdi bahçe yemyeşil, hava da çok temiz.",
           "Tren sonunda deniz kıyısındaki küçük istasyona vardığında, yolcular çantalarını aldılar, sürücüye teşekkür ettiler ve akşam yemeğinin beklediği limanın parlak ışıklarına doğru yavaşça yürüdüler."),
    "es": (("La biblioteca abrió en 1923 y tiene 45 salas y 300 sillas.",
            "1923|mil novecientos veintitrés", "45|cuarenta y cinco|40 y 5", "300|trescientas|trescientos"),
           ("El Dr. López y la Sra. García se vieron cerca del puente viejo.", ["dr|doctor", "sra|señora"], 1),
           "¿Oíste la lluvia anoche? ¡Sí, fue maravillosa! Ahora el jardín está verde, y el aire es fresco.",
           "Cuando el tren llegó por fin a la pequeña estación junto al mar, los viajeros recogieron sus maletas, dieron las gracias al conductor y caminaron despacio hacia las luces del puerto, donde los esperaba la cena."),
    "de": (("Die Bibliothek wurde 1923 eröffnet und hat 45 Räume und 300 Stühle.",
            "1923|neunzehnhundertdreiundzwanzig|neunzehnhundert dreiundzwanzig", "45|fünfundvierzig", "300|dreihundert"),
           ("Dr. Müller und Frau Braun trafen sich z. B. an der alten Brücke.", ["dr|doktor", "z b|zum beispiel|zb"], 1),
           "Hast du gestern Nacht den Regen gehört? Ja, es war wunderbar! Jetzt ist der Garten grün, und die Luft ist frisch.",
           "Als der Zug endlich den kleinen Bahnhof am Meer erreichte, nahmen die Reisenden ihre Taschen, dankten dem Fahrer und gingen langsam auf die hellen Lichter des Hafens zu, wo das Abendessen wartete."),
    "fr": (("La bibliothèque a ouvert en 1923 et compte 45 salles et 300 chaises.",
            "1923|mille neuf cent vingt-trois|mil neuf cent vingt-trois", "45|quarante-cinq", "300|trois cents|trois cent"),
           ("Le Dr Martin et Mme Petit se sont vus près du vieux pont.", ["dr|docteur", "mme|madame"], 1),
           "As-tu entendu la pluie cette nuit ? Oui, c'était merveilleux ! Maintenant le jardin est vert, et l'air est frais.",
           "Quand le train arriva enfin à la petite gare au bord de la mer, les voyageurs prirent leurs valises, remercièrent le conducteur et marchèrent lentement vers les lumières du port, où le dîner les attendait."),
    "pt": (("A biblioteca abriu em 1923 e tem 45 salas e 300 cadeiras.",
            "1923|mil novecentos e vinte e três", "45|quarenta e cinco|40 e 5", "300|trezentas|trezentos"),
           ("O Dr. Silva e a Sra. Costa encontraram-se perto da ponte velha.", ["dr|doutor", "sra|senhora"], 1),
           "Você ouviu a chuva ontem à noite? Sim, foi maravilhosa! Agora o jardim está verde, e o ar está fresco.",
           "Quando o trem finalmente chegou à pequena estação junto ao mar, os viajantes pegaram as malas, agradeceram ao motorista e caminharam devagar até as luzes do porto, onde o jantar esperava por eles."),
    "id": (("Perpustakaan itu dibuka pada tahun 1923 dan memiliki 45 ruangan dan 300 kursi.",
            "1923|seribu sembilan ratus dua puluh tiga|sembilan belas dua puluh tiga", "45|empat puluh lima", "300|tiga ratus"),
           ("Dr. Hadi dan Prof. Wati bertemu di dekat jembatan tua.", ["dr|dokter|doktor", "prof|profesor"], 1),
           "Apakah kamu mendengar hujan tadi malam? Ya, itu sangat indah! Sekarang kebun menjadi hijau, dan udara terasa segar.",
           "Ketika kereta akhirnya tiba di stasiun kecil di tepi laut, para penumpang mengambil tas mereka, berterima kasih kepada masinis dan berjalan perlahan menuju lampu pelabuhan, tempat makan malam sudah menunggu."),
    "vi": (("Thư viện mở cửa năm 1923 và có 45 phòng và 300 chiếc ghế.",
            "1923|51923|một nghìn chín trăm hai mươi ba|một ngàn chín trăm hai mươi ba|một chín hai ba", "45|bốn mươi lăm|bốn lăm", "300|ba trăm"),
           ("Anh Nam sống ở TP. Huế và làm việc gần cây cầu cũ.", ["tp|thành phố"], 1),
           "Bạn có nghe thấy tiếng mưa đêm qua không? Có, thật là tuyệt vời! Bây giờ khu vườn rất xanh, và không khí trong lành.",
           "Khi đoàn tàu cuối cùng cũng đến nhà ga nhỏ bên bờ biển, các hành khách lấy hành lý, cảm ơn người lái tàu và đi chậm rãi về phía ánh đèn của bến cảng, nơi bữa tối đang chờ họ."),
    "sv": (("Biblioteket öppnade 1923 och har 45 rum och 300 stolar.",
            "1923|nittonhundratjugotre|nitton hundra tjugotre|nittonhundra tjugotre", "45|fyrtiofem|40 och 5", "300|trehundra|tre hundra"),
           ("Dr. Lund och prof. Berg möttes vid den gamla bron.", ["dr|doktor", "prof|professor"], 1),
           "Hörde du regnet i natt? Ja, det var underbart! Nu är trädgården grön, och luften är frisk.",
           "När tåget äntligen kom fram till den lilla stationen vid havet, tog resenärerna sina väskor, tackade föraren och gick långsamt mot hamnens ljus, där middagen väntade på dem."),
    "da": (("Biblioteket åbnede i 1923 og har 45 rum og 300 stole.",
            "1923|1900 og 23|nittenhundrede og tre og tyve|nittenhundrede og treogtyve|nitten hundrede treogtyve|nittenhundrede treogtyve|nitten treogtyve", "45|fem og fyrre|femogfyrre", "300|trehundrede|tre hundrede"),
           ("Dr. Holm og hr. Berg mødtes ved den gamle bro.", ["dr|doktor", "hr|herr"], 1),
           "Hørte du regnen i nat? Ja, det var vidunderligt! Nu er haven grøn, og luften er frisk.",
           "Da toget endelig nåede den lille station ved havet, tog de rejsende deres tasker, takkede føreren og gik langsomt mod havnens lys, hvor aftensmaden ventede på dem."),
    "fi": (("Kirjasto avattiin vuonna 1923, ja siinä on 45 huonetta ja 300 tuolia.",
            "1923|tuhat yhdeksänsataa kaksikymmentäkolme|tuhatyhdeksänsataakaksikymmentäkolme", "45|neljäkymmentäviisi|neljäkymmentä viisi", "300|kolmesataa|kolme sataa"),
           ("Tri Virtanen ja prof. Laine tapasivat vanhan sillan luona.", ["tri|tohtori", "prof|professori"], 1),
           "Kuulitko sateen viime yönä? Kyllä, se oli ihanaa! Nyt puutarha on vihreä, ja ilma on raikas.",
           "Kun juna viimein saapui pienelle asemalle meren rannalle, matkustajat ottivat laukkunsa, kiittivät kuljettajaa ja kävelivät hitaasti kohti sataman valoja, missä illallinen odotti heitä."),
    "it": (("La biblioteca ha aperto nel 1923 e ha 45 sale e 300 sedie.",
            "1923|millenovecentoventitré|mille novecento ventitré", "45|quarantacinque", "300|trecento"),
           ("Il dott. Rossi e il sig. Bianchi si sono visti vicino al vecchio ponte.", ["dott|dottor|dottore", "sig|signor|signore"], 1),
           "Hai sentito la pioggia stanotte? Sì, è stata meravigliosa! Ora il giardino è verde, e l'aria è fresca.",
           "Quando il treno arrivò finalmente alla piccola stazione vicino al mare, i viaggiatori presero le valigie, ringraziarono il conducente e camminarono lentamente verso le luci del porto, dove li aspettava la cena."),
    "nl": (("De bibliotheek werd in 1923 geopend en heeft 45 kamers en 300 stoelen.",
            "1923|negentienhonderddrieëntwintig|negentien drieëntwintig|negentienhonderd drieëntwintig", "45|vijfenveertig", "300|driehonderd|drie honderd"),
           ("Dr. Bakker en prof. Visser zagen elkaar bij de oude brug.", ["dr|dokter|doctor", "prof|professor"], 1),
           "Heb je vannacht de regen gehoord? Ja, het was prachtig! Nu is de tuin groen, en de lucht is fris.",
           "Toen de trein eindelijk het kleine station aan zee bereikte, pakten de reizigers hun tassen, bedankten de machinist en liepen langzaam naar de lichten van de haven, waar het avondeten op hen wachtte."),
    "pl": (("Biblioteka została otwarta w 1923 roku i ma 45 sal oraz 300 krzeseł.",
            "1923|tysiąc dziewięćset dwudziestym trzecim|tysiąc dziewięćset dwadzieścia trzy", "45|czterdzieści pięć", "300|trzysta"),
           ("Prof. Nowak i dr Zieliński spotkali się przy starym moście.", ["prof|profesor", "dr|doktor"], 1),
           "Czy słyszałeś deszcz tej nocy? Tak, to było cudowne! Teraz ogród jest zielony, a powietrze jest świeże.",
           "Kiedy pociąg wreszcie dotarł do małej stacji nad morzem, podróżni zabrali swoje torby, podziękowali maszyniście i poszli powoli w stronę świateł portu, gdzie czekała na nich kolacja."),
    "cs": (("Knihovna byla otevřena v roce 1923 a má 45 místností a 300 židlí.",
            "1923|tisíc devět set dvacet tři|devatenáct set dvacet tři", "45|čtyřicet pět", "300|tři sta"),
           ("Dr. Novák a prof. Dvořák se sešli u starého mostu.", ["dr|doktor", "prof|profesor"], 1),
           "Slyšel jsi v noci déšť? Ano, bylo to nádherné! Teď je zahrada zelená, a vzduch je svěží.",
           "Když vlak konečně dorazil na malé nádraží u moře, cestující si vzali své tašky, poděkovali strojvedoucímu a pomalu šli ke světlům přístavu, kde na ně čekala večeře."),
    "hu": (("A könyvtár 1923-ban nyílt meg, és 45 terme és 300 széke van.",
            "1923-ban|ezerkilencszázhuszonháromban|ezerkilencszáz huszonháromban", "45|negyvenöt", "300|háromszáz"),
           ("Dr. Kovács és prof. Szabó a régi hídnál találkoztak.", ["dr|doktor", "prof|professzor"], 1),
           "Hallottad az esőt az éjjel? Igen, csodálatos volt! Most a kert zöld, és a levegő friss.",
           "Amikor a vonat végre megérkezett a tenger melletti kis állomásra, az utasok fogták a táskáikat, megköszönték a vezetőnek az utat, és lassan elindultak a kikötő fényei felé, ahol a vacsora várta őket."),
    "hr": (("Knjižnica je otvorena 1923 i ima 45 soba i 300 stolica.",
            "1923|tisuću devetsto dvadeset tri|tisuću devetsto dvadeset i tri|hiljadu devetsto dvadeset tri|tisuću devetsto dvadeset treće", "45|četrdeset pet|četrdeset i pet", "300|tristo|tri stotine"),
           ("Dr. Horvat i prof. Marić sreli su se kod starog mosta.", ["dr|doktor", "prof|profesor"], 1),
           "Jesi li čuo kišu sinoć? Da, bila je prekrasna! Sada je vrt zelen, a zrak je svjež.",
           "Kad je vlak napokon stigao na malu postaju uz more, putnici su uzeli svoje torbe, zahvalili vozaču i polako krenuli prema svjetlima luke, gdje ih je čekala večera."),
    "ro": (("Biblioteca a fost deschisă în 1923 și are 45 de săli și 300 de scaune.",
            "1923|o mie nouă sute douăzeci și trei|1920 și trei", "45|patruzeci și cinci|40 și 5", "300|trei sute"),
           ("Dr. Popescu și prof. Ionescu s-au întâlnit lângă podul vechi.", ["dr|doctor|doctorul", "prof|profesor|profesorul"], 1),
           "Ai auzit ploaia azi-noapte? Da, a fost minunată! Acum grădina este verde, iar aerul este proaspăt.",
           "Când trenul a ajuns în sfârșit la gara mică de lângă mare, călătorii și-au luat bagajele, i-au mulțumit conductorului și au mers încet spre luminile portului, unde îi aștepta cina."),
    "uk": (("Бібліотеку відкрили у 1923 році, і вона має 45 кімнат та 300 стільців.",
            "1923|тисяча дев'ятсот двадцять третьому|тисяча дев'ятсот двадцять три", "45|сорок п'ять", "300|триста"),
           ("Проф. Коваленко живе на вул. Садовій біля старого мосту.", ["проф|професор", "вул|вулиці|вулиця"], 1),
           "Ти чув дощ минулої ночі? Так, це було чудово! Тепер сад зелений, а повітря свіже.",
           "Коли потяг нарешті прибув на маленьку станцію біля моря, мандрівники взяли свої сумки, подякували машиністу і повільно пішли до вогнів порту, де на них чекала вечеря."),
    "ru": (("Библиотека открылась в 1923 году, в ней 45 комнат и 300 стульев.",
            "1923|тысяча девятьсот двадцать третьем|тысяча девятьсот двадцать три", "45|сорок пять", "300|триста"),
           ("Проф. Иванов живёт на ул. Садовой возле старого моста.", ["проф|профессор", "ул|улице|улица"], 1),
           "Ты слышал дождь прошлой ночью? Да, это было чудесно! Теперь сад зелёный, а воздух свежий.",
           "Когда поезд наконец прибыл на маленькую станцию у моря, путешественники взяли свои сумки, поблагодарили машиниста и медленно пошли к огням порта, где их ждал ужин."),
    "hi": (("पुस्तकालय में 45 कमरे और 300 कुर्सियाँ हैं, और यहाँ 12 लोग काम करते हैं।",
            "45|पैंतालीस|पैतालीस|४५", "300|तीन सौ|३००", "12|बारह|१२"),
           ("डॉ. शर्मा और प्रो. वर्मा पुराने पुल के पास मिले।", ["डॉ|डौ|डॉक्टर|डाक्टर", "प्रो|प्रोफेसर|प्रोफ़ेसर"], 1),
           "क्या तुमने कल रात बारिश सुनी? हाँ, वह बहुत सुंदर थी! अब बगीचा हरा है, और हवा ताज़ी है।",
           "जब रेलगाड़ी आखिरकार समुद्र के किनारे छोटे स्टेशन पर पहुँची, तो यात्रियों ने अपने थैले उठाए, चालक को धन्यवाद दिया और धीरे-धीरे बंदरगाह की रोशनी की ओर चले, जहाँ रात का खाना उनका इंतज़ार कर रहा था।"),
    "ar": (("في المكتبة ٤٥ غرفة و 300 كرسي، ويعمل فيها ١٢ موظفا.",
            "45|خمس وأربعون|خمسة وأربعون|خمس وأربعين|خمسة وأربعين", "300|ثلاثمائة|ثلاثمئة|ثلاث مئة|ثلاث مائة", "12|اثنا عشر|اثنا عشرة|اثني عشر|إثنا عشر"),
           ("وصل د. أحمد إلى الجسر القديم في الصباح.", ["د|الدكتور|دكتور"], 1),
           "هل سمعت المطر الليلة الماضية؟ نعم، كان رائعا جدا! الآن أصبحت الحديقة خضراء؛ والهواء نقي.",
           "عندما وصل القطار أخيرا إلى المحطة الصغيرة قرب البحر، أخذ المسافرون حقائبهم، وشكروا السائق، ثم ساروا ببطء نحو أضواء الميناء، حيث كان العشاء في انتظارهم."),
}

# The same sentence with and without harakat: both have to be understood, and the marks must not garble it.
_AR_TASHKEEL = "ذَهَبَ الوَلَدُ إِلَى المَدْرَسَةِ وَقَرَأَ كِتَابًا جَمِيلًا عَنِ البَحْرِ."
_AR_PLAIN = "ذهب الولد إلى المدرسة وقرأ كتابا جميلا عن البحر."

LANGUAGES: tuple[str, ...] = tuple(_ROWS)


def probes(langs: list[str] | None = None) -> list[Probe]:
    out: list[Probe] = []
    for lang, (numbers, abbreviations, punctuation, long) in _ROWS.items():
        if langs and lang not in langs:
            continue
        text, *groups = numbers
        same = _n(*groups)
        out.append(Probe(lang, "numbers", text, same, tuple(g[0] for g in same)))
        text, groups, sentences = abbreviations
        same = _n(*groups)
        out.append(Probe(lang, "abbreviations", text, same, tuple(g[0] for g in same), sentences))
        out.append(Probe(lang, "punctuation", punctuation, sentences=3))
        out.append(Probe(lang, "long", long))
        if lang == "ar":
            out.append(Probe(lang, "vocalized", _AR_TASHKEEL))
            out.append(Probe(lang, "unvocalized", _AR_PLAIN))
    return out
