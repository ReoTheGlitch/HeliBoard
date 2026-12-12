#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Builds the Arabic and Arabizi slang word lists: crude and sexting words, insults, flirting words and
next-word predictions (bigrams) for sexting. Private use keyboard; the user asked for crude words.
Adults only: nothing that involves or hints at minors, no incest, bestiality or rape words (checked by
BANNED_AR / BANNED_LATIN, the script stops if one gets in).

usage: python3 slang_ar-build.py slang_ar.combined arabizislang_en.combined
needs: wordfreq 3.1.1 (pip install wordfreq), data CC BY-SA 4.0, for the frequencies of the Arabic words
then:  python3 slang_en-emoji.py slang_ar.combined slang_ar-emoji.txt
       python3 slang_en-emoji.py arabizislang_en.combined arabizislang_en-emoji.txt

Format (read by CombinedInputOutput.kt), see slang_en-predictions.py:
 " word=X,f=N[,possibly_offensive=true]"   unigram, f 0..255
 "  bigram=Y,f=M"                          after X, predict Y; Y is a word of the same file and M >= f(Y) + 10
"""
import re, sys, time
from wordfreq import zipf_frequency

# ---------------------------------------------------------------------------------------------------------
# Arabic script
# Wiktionary (CC BY-SA 4.0), reviewed picks from Category:Arabic vulgarities, Egyptian / South Levantine /
# North Levantine / Moroccan / Hijazi / Tunisian / Iraqi Arabic vulgarities, Arabic / Egyptian Arabic /
# South Levantine Arabic derogatory terms, Arabic offensive terms, Arabic ethnic slurs, Egyptian Arabic slang,
# Arabic slang, ar:Sex, ar:Genitalia, ar:Sexuality, arz:Sex, ajp:Sex, ary:Sex. Single words only;
# political and religious insults, rape, incest, words whose meaning was unclear and words that are mostly
# used for something else (علق: to hang / comment) were left out.
AR_WIKT = """أير زب زبر شرموطة عاهرة عرص قحبة كس ناك خراء خرا احا خول طيز لبوة سكس انتاك بعبص منيك خري
زامل زك طبون قلاوي نيك أملط تجليخ ينعن عير ناچ داعر شاذ قواد لوطي مأبون مخنث مومس مومسة نغل عاهر زنجي
سحاقية استمناء جماع ضاجع نكاح صفن قضيب محن عنتيل
"""
# written for this app: crude and sexual words of Egyptian (eg), Levantine (lev), Gulf (gulf), Iraqi and
# Maghrebi (mag) Arabic and standard Arabic, with the possessive forms people type (my / your / her)
AR_CRUDE = """
زبي زبك زبه زبري زبرك زبره اير ايري ايرك ايره عيري عيرك قضيبي قضيبك قضيبه
كسي كسك كسها كسكي كسمك كسامك كوس فرج فرجي فرجك فرجها مهبل مهبلي مهبلك طبوني طبونك زنبور بظر بظرك
طيزي طيزك طيزها طيزه طياز مكوة مكوتك مكوتي خرم خرمك خرمها
بز بزك بزاز بزازي بزازك بزازها بزازكي نهود نهودك نهد نهدك ثدي اثداء حلمة حلمات حلماتك حلماتي حلماتها
بيضات بيضاتي بيضاتك خصية خصيتين خصيتي
نيكة نيكه نيكني نيكيني نيكها نيكك انيك انيكك انيكها انيكه انيككم ينيك ينيكني ينيكك ينيكها تنيك تنيكني
ناكني ناكها نكت نكتك نكتها نكتني هنيكك هانيكك بنيكك بنيكها نياك نياكة منيوك منيوكة منايك
متناك متناكة متناكين اتناك اتناكت تتناك يتناك نحويك
مص مصي مصه مصيه مصها مصلي مصيلي امص امصه امصلك امصك امصها يمص تمص تمصي مصة
لحس الحس الحسك الحسه الحسلك الحسي الحسيلي لحسلي يلحس تلحس الحسها لحسة
جلخ بجلخ جلخت جلق
هايج هايجة هيجان هيجانة هيجاني ممحون ممحونة محنة شرقان شرقانة مبلولة مبلول منتصب
شرموط شراميط شرموطتي شرمطة قحبتي قحاب عاهرات لبوتي نياكة فاجرة داعرة
الشرموطة القحبة المتناكة اللبوة العرص المنيوك
معرص عرصة ديوث خولات زق خرة خره
"""
# written for this app: insults that are not sexual (not marked offensive, like "idiot" in English)
AR_INSULTS = """كلب كلبة حمار حمارة حيوان حيوانة غبي غبية اهبل هبلة عبيط عبيطة اهطل زفت زبالة وسخ وسخة حقير حقيرة
واطي تافه جحش بغل خنزيرة مكلخ يلعن طز الكلب الوسخة
"""
AR_INSULTS_OFF = "متخلف متخلفة"
# written for this app: flirting and sexting words, not marked offensive
AR_FLIRT = """حبيبي حبيبتي حبي حياتي روحي قلبي عمري عيوني قمر جميلة حلوة حلو مزة مز موزة جامدة جامد صاروخ
مثيرة مثير سكسي نار بوسة بوس بوسني بوسيني ابوسك بوسك بوستك حضن حضني حضنك احضنك اشتقتلك اشتقتلي وحشتيني
وحشتني بحبك احبك بعشقك اعشقك عشقي غرامي دلوعة دلوعتي تقبريني تقبرني فديتك فديتج مزيونة مزيون مهضومة
شفايف شفايفك شفايفي شفتيك رقبتك جسمك جسمي فخادك فخاد رجليكي رجليك لسانك لساني ريحتك سريري تعالي تعال
عريانة عريان ملط هدومك تيابك اشلحي شلحي اقلعي قلعي كلوت كلوتك سنتيان ستيان لانجري عايزك عاوزك عايزاك
عايزة عايز ياكي اياكي ابيك ابغاك اريدك مشتهيك اشتهيك سخن سخنة مولعة مولع شهوة شهوتي شهوتك اركبي افتحي
وريني فرجيني صوريلي جواكي جوايا بقك تمك نامي
"""
AR_BIGRAMS = """
يا@240: شرموطة قحبة منيوكة متناكة لبوة ممحونة حبيبتي حبيبي روحي قلبي عمري قمر ابن عرص خول كلب حمار حيوان
ابن@240: الشرموطة القحبة المتناكة الكلب الوسخة العرص اللبوة المنيوك
كس@240: امك
نيك@235: امك كسي طيزي
يلعن@235: ابوك امك دينك شكلك
انتي@235: شرموطة قحبة منيوكة متناكة لبوة حلوة جميلة مزة نار ملكي شرموطتي قحبتي
انت@230: حلو ملكي عرص خول حمار كلب منيوك
مص@240: زبي زبري ايري بيضاتي
مصي@240: زبي زبري ايري بيضاتي
امص@240: زبك كسك بزازك شفايفك حلماتك لسانك
الحس@240: كسك طيزك بزازك رقبتك جسمك كسها
الحسي@240: زبي بيضاتي طيزي
انيك@240: كسك طيزك امك بقك تمك كسها
نيكني@235: جامد اكتر بقوة يا
عايز@240: انيكك امص الحس ابوسك احضنك اشوفك
عايزة@240: زبك اتناك امص امصه حضنك
بدي@240: نيكك ياكي اياكي بوسك مص الحس زبك كسك شوفك
زبي@235: واقف في جوا بين
زبك@235: كبير حلو في واقف جوايا
كسك@235: حلو مبلول نار سخن ضيق
كسي@235: مبلول مولع عايز نار
طيزك@230: حلوة كبيرة نار طرية
بزازك@230: حلوة كبيرة نار طرية
جسمك@230: نار حلو سخن يجنن
حبيبي@235: تعال وحشتني بحبك انا نيكني
حبيبتي@235: تعالي وحشتيني بحبك انا اقلعي
اقلعي@235: هدومك الكلوت السنتيان
وريني@235: بزازك طيزك كسك جسمك
فرجيني@235: بزازك طيزك كسك جسمك
صوريلي@235: بزازك طيزك كسك جسمك
اركبي@235: زبي فوقي عليه
افتحي@235: رجليكي رجليك بقك تمك
انزل@235: جواكي فيكي عليكي
تعالي@230: هنا السرير جنبي عندي
بموت@235: فيكي فيك
هايج@230: عليكي اوي جدا
هايجة@230: عليك اوي
ممحونة@230: على اوي كتير
ابوس@235: شفايفك رقبتك جسمك
"""
BANNED_AR = re.compile(r"طفل|اطفال|أطفال|قاصر|صغير|بنوت|مراهق|تلميذ|مدرسة|اخت|أخت|اخو|أخو|بنتي|محارم|اغتصاب|اغتصب|"
                       r"مغتصب|عذراء|عذري|بهائم")
AR_WORD_RE = re.compile(r"^[ء-يچگڤ]{1,24}$")

# ---------------------------------------------------------------------------------------------------------
# Arabizi (Arabic in Latin letters with 2 3 5 7 8 9 for the sounds English has no letter for), all written
# for this app, with the spellings people use for Egyptian (eg), Levantine (lev), Gulf and Maghrebi Arabic
LA_CRUDE = """
nik neek nek nikni neekni nikha nikak nikek nikik aneek anik aneekek anikak anikek anikik aneekha
haneekek hanikik baneekek banikik bnikek bneekek nikmok nikomak
mtnaka metnaka mitnaka mtnak metnak atnak atnek mnyok manyok manyouk mnyoka manyouka manyoka
sharmota sharmouta sharmoota sharmot sharameet sharmoty sharmouti a7ba 9a7ba qa7ba kahba a7bti kahbat
labwa lab2a 3ahra 3ars 3rs m3ars me3aras m3arras 3arsa dayoos dayyouth 5awal khawal 5wal 5ol
lou6i loo6i luti shaz shaaz zamel zaml 3ele2 mabon ma2boon
kos koss kuss kosomak kosomk kosomok kosemak kosi kossi kosik kosek kossek kossik kosha kosaha
zeb zob zebi zobi zebby zebbi zebak zobak zebo zobo zbr zobr zebr zobri zebri zobrak ayr ayre ayri ayrak eyri
3eer 3eri teez tiz teezi teezak teezek teezik tizik tizek teezha
bzaz bazaz bezaz bzazi bazazek bzazek bzazik bazazha b2zaz
beydat beedati beydati beydatak 7almat 7almatek
taboun tabon 9lawi qlawi zok
mos mosi mossi mosy mosso moseeli mossili amos amoso amosak amosek amos-lak l7as el7as al7as il7as
el7asi l7asili al7asek al7asak bal7as ma9
jalkh bjalekh jale5 jalakht
hayeg hayga hayja hayej mam7oun mam7ouna mam7oona mam7oune ma7na shar2an shar2ana shar2ane mablola
mabloula mablool mablole wa2ef
7wa n7wik t7wa
a7a e5ra 5ara khara kharra zift zebala 2a7ba
"""
LA_INSULTS = """kalb kalba 7mar 7mara 7ayawan 7ayawana ghabi ghabeya 8abi ahbal habla 3abeet 3abeeta ahtal
wes5 wes5a wesekh 7a2eer wa6i tafeh ja7sh baghl 5anzeer mkale5 yel3an yil3an yl3n abook abouk abok omak omk
emak omik deenak deenik shaklak
"""
LA_FLIRT = """7abibi habibi 7abibti habibti 7obi hobi 7ayati hayati rou7i ro7i roo7i 2albi albi galbi 3omri omri
3oyouni 3youni amar 2amar gamila 7elwa helwa 7elw helw moza mozza gamda gamed sarookh sexy nar
boosa bosa bousa bawsik abousek aboosek abosek bosni boseeni boosni booseeni bousni 7odn 7odni 7odnak
a7dnek a7dnik a7danek wa7ashteeni wa7ashtini wa7shteeni wa7ashtni ishta2tellik eshta2tlek eshta2tlik
ba7ebek ba7bek bahebek b7bk ba7ebak bahebak ba3sha2ek a3sha2ek fdeetek fdetk fadaitek mazyona mazyoona
mahdoume t2breeni to2borni shafayef shafayfek gesmek gesmik jesmek jismek gesmi jismi lsanek lesanek
sreeri srir ta3ali t3ali ta3al 3eryana 3aryana 3ryana 3eryan malat hdoomek hdomek hdomik tyabek kalot
kilot kalotek setyan lingerie 3ayzak 3ayzek 3awzak 3awzek 3ayez 3ayz 3awez 3ayza 3ayzah 3awza
badi baddi bdi iyaki yaki ayaki abeek abeech abghak areedak mesht8eek sokhn sokhna mwal3a mwala3
shahwa shahwti erkabi efta7i warini wareeni farjini sawarili gowaki gowaya bo2ak tomek nami
"""
LA_BIGRAMS = """
ya@240: sharmota sharmouta a7ba 9a7ba mtnaka labwa mam7ouna 7abibti habibti 7abibi habibi rou7i 2albi albi 3omri amar 2amar kalb 7mar ibn 3ars khawal
ibn@235: el il sharmota a7ba kalb mtnaka
el@225: sharmota a7ba kalb mtnaka wes5a
il@225: sharmota a7ba kalb mtnaka wes5a
kos@240: omak omk emak
koss@240: omak omk emak
kuss@240: omak omk emak
nik@235: omak mok kosi teezi
yel3an@235: abook abouk omak deenak shaklak
yil3an@235: abook abouk omak deenak shaklak
yl3n@235: abook abouk omak deenak shaklak
inti@235: sharmota sharmouta a7ba mtnaka labwa 7elwa helwa gamda moza nar sharmoty
enti@235: sharmota sharmouta a7ba mtnaka labwa 7elwa helwa gamda moza nar sharmoty
enty@235: sharmota sharmouta a7ba mtnaka labwa 7elwa helwa gamda moza nar sharmoty
mosi@240: zebi zobi zebby zobri ayri beydati
mossi@240: zebi zobi zebby zobri ayri beydati
mosy@240: zebi zobi zebby zobri ayri beydati
amos@240: zebak zobak kosek kossik bzazek shafayfek
al7as@240: kosek kossik teezek bzazek gesmek
el7as@240: kosek kossik teezek bzazek gesmek
el7asi@240: zebi zobi beydati teezi
aneek@240: kosek kossik teezek teezik omak
anik@240: kosek kossik teezek teezik omak
nikni@235: gamed aktar ya
neekni@235: gamed aktar ya
3ayez@240: aneekek anikek abousek a7dnek ashofek amos al7as
3ayz@240: aneekek anikek abousek a7dnek ashofek amos al7as
3awez@240: aneekek anikek abousek a7dnek ashofek amos al7as
3ayza@240: zobak zebak atnak amoso amos 7odnak
3awza@240: zobak zebak atnak amoso amos 7odnak
badi@240: nikek iyaki yaki bosek mos l7as zebak kossik shoufek
baddi@240: nikek iyaki yaki bosek mos l7as zebak kossik shoufek
bdi@240: nikek iyaki yaki bosek mos l7as zebak kossik shoufek
zebi@235: wa2ef fi gowa
zobi@235: wa2ef fi gowa
zebby@235: wa2ef fi gowa
zebak@235: kbeer 7elw fi wa2ef gowaya
zobak@235: kbeer 7elw fi wa2ef gowaya
kosek@235: 7elw helw mablool nar sokhn day2
kossek@235: 7elw helw mablool nar sokhn day2
kosik@235: 7elw helw mablool nar sokhn day2
kossik@235: 7elw helw mablool nar sokhn day2
kosi@235: mablool mwala3 3ayez nar
teezek@230: 7elwa helwa kbeera nar
teezik@230: 7elwa helwa kbeera nar
bzazek@230: 7elwa helwa kbeera nar
bazazek@230: 7elwa helwa kbeera nar
7abibti@235: ta3ali wa7ashteeni ba7ebek ana
habibti@235: ta3ali wa7ashteeni ba7ebek ana
7abibi@235: ta3al wa7ashtni ba7ebak nikni ana
habibi@235: ta3al wa7ashtni ba7ebak nikni ana
e2la3i@235: hdoomek hdomek el kalotek
2la3i@235: hdoomek hdomek el kalotek
warini@235: bzazek teezek kosek gesmek
wareeni@235: bzazek teezek kosek gesmek
erkabi@235: zebi fo2i 3aleh
efta7i@235: reglek reglaiki bo2ak tomek
bamoot@235: feeki fiki feek fik
bmoot@235: feeki fiki feek fik
a7a@225: ya
"""
BANNED_LATIN = re.compile(r"tefl|6efl|atfal|2asir|asir$|sghir|sgheer|so3'ayr|soghayar|morahe2|mora8e2|talmeez|"
                          r"benti|binti|o5t|okht|ekht|ukht|a5ti|o5ay|a5oya|akhoya|maharem|mahaarem|ightisab|"
                          r"eghtesab|mughtasib|3athra|3azra|^teen|teenage|kid|child|baby|little|young|incest|rape")
LA_WORD_RE = re.compile(r"^[a-z0-9][a-z0-9'-]{0,23}$")


def f_ar(w, low=95):
    """same mapping as slang_en: f = 60 + (zipf - 1) * 140/6, clamped to 200, at least `low`"""
    z = zipf_frequency(w, "ar")
    return max(low, min(200, int(60 + (z - 1) * 140 / 6))) if z else low


def common_f_ar(w):
    """everyday words that are only here as first / second word of a bigram: modest f"""
    return max(80, min(120, f_ar(w, 80)))


def parse_bigrams(text):
    table = {}
    for line in text.strip().splitlines():
        if not line.strip(): continue
        head, _, rest = line.partition(":")
        m = re.match(r"^(\S+?)(?:@(\d+))?$", head.strip())
        first, top = m.group(1), int(m.group(2) or 240)
        targets = table.setdefault(first, {})
        for i, t in enumerate(rest.split()):
            if t == first: continue
            targets[t] = max(targets.get(t, 0), max(175, top - 5 * i))
    return table


def build(header, groups, bigrams, word_re, banned, word_f, common_f, variants=lambda w: []):
    words = {}  # word -> [f, offensive]
    counts = {}

    def check(w):
        if not word_re.match(w): raise SystemExit("bad token: " + w)
        if banned.search(w): raise SystemExit("banned word: " + w)

    for name, text, off in groups:
        n = 0
        for w in text.split():
            for v in [w, *variants(w)]:
                check(v)
                if v in words:
                    words[v][1] = words[v][1] or off  # only ever add the flag
                    continue
                words[v] = [word_f(v), off]
                n += 1
        counts[name] = n
    table = parse_bigrams(bigrams)
    n = 0
    for first, targets in table.items():
        for w in [first, *targets]:
            check(w)
            if w not in words:
                words[w] = [common_f(w), False]
                n += 1
    counts["bigram words"] = n
    for first, targets in table.items():
        for t in targets:
            targets[t] = min(255, max(targets[t], words[t][0] + 10))
    out = [header.replace("DATE", str(int(time.time())))]
    for w, (f, off) in sorted(words.items(), key=lambda x: (-x[1][0], x[0])):
        out.append(f" word={w},f={f}" + (",possibly_offensive=true" if off else ""))
        for t, bf in sorted(table.get(w, {}).items(), key=lambda x: (-x[1], x[0])):
            out.append(f"  bigram={t},f={bf}")
    nb = sum(len(t) for t in table.values())
    print(f"{header.split(',')[0]}: {len(words)} words, {sum(v[1] for v in words.values())} offensive, "
          f"{len(table)} bigram first words, {nb} bigrams; added {counts}")
    return "\n".join(out) + "\n"


def ta_marbuta(w):
    """people often type ه for ة at the end of a word: add that spelling too"""
    return [w[:-1] + "ه"] if w.endswith("ة") else []


def main(ar_out, la_out):
    ar = build("dictionary=slang:ar,locale=ar,description=Arabic slang,date=DATE,version=1",
               [("wiktionary", AR_WIKT, True), ("crude", AR_CRUDE, True), ("insults", AR_INSULTS, False),
                ("insults offensive", AR_INSULTS_OFF, True), ("flirt", AR_FLIRT, False)],
               AR_BIGRAMS, AR_WORD_RE, BANNED_AR, f_ar, common_f_ar, ta_marbuta)
    # wordfreq has no Arabizi: fixed frequencies, high enough not to be corrected to English words
    la = build("dictionary=arabizislang:en,locale=en,description=Arabizi slang,date=DATE,version=1",
               [("crude", LA_CRUDE, True), ("insults", LA_INSULTS, False), ("flirt", LA_FLIRT, False)],
               LA_BIGRAMS, LA_WORD_RE, BANNED_LATIN, lambda w: 105, lambda w: 95)
    open(ar_out, "w", encoding="utf-8").write(ar)
    open(la_out, "w", encoding="utf-8").write(la)


if __name__ == "__main__":
    main(*sys.argv[1:3])
