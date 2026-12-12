# Dictionaries in the app

Besides the dictionaries that come with HeliBoard, these are in `app/src/main/assets/dicts`:

| File | Language | What | Source | License |
|---|---|---|---|---|
| `main_ar.dict` | Arabic | standard Arabic words, by Rafail Mastoras | [aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries) (`dictionaries/main_ar.dict`) | Apache-2.0 ([aosp-dictionary-tools](https://github.com/remi0s/aosp-dictionary-tools)) |
| `dialects_ar.dict` | Arabic | Egyptian, Gulf and Levantine words | [arabic-dialects-arabizi-3amiya-dictionary](https://github.com/moh654456/arabic-dialects-arabizi-3amiya-dictionary) (`heliboard_arabic_dialects.dict`) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `arabizi_en.dict` | English | Arabizi / Franco (Arabic in Latin letters) | same (`heliboard_arabizi.dict`) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `slang_en.dict` | English | slang, chat abbreviations, crude and sexting words and slurs, with next-word predictions for sexting (2,148 words, 1,845 bigrams) and sexting emoji after crude words (🍆 after dick, 🍑 after ass), for private use; all vulgar words and slurs are marked possibly offensive, so "Block offensive words" hides them | word list from [Wiktionary](https://en.wiktionary.org) categories (CC BY-SA 4.0) and a list written for this app, frequencies from [wordfreq](https://github.com/rspeer/wordfreq) 3.1.1 (CC BY-SA 4.0); see [dictionaries/slang_en-SOURCES.md](dictionaries/slang_en-SOURCES.md) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `slang_ar.dict` | Arabic | crude and sexting words, insults and slurs of Egyptian, Levantine, Gulf, Iraqi and Maghrebi Arabic, flirting words, next-word predictions for sexting and sexting emoji (467 words, 188 bigrams), for private use; vulgar words and slurs are marked possibly offensive | word list from [Wiktionary](https://en.wiktionary.org) categories (CC BY-SA 4.0) and a list written for this app, frequencies from [wordfreq](https://github.com/rspeer/wordfreq) 3.1.1 (CC BY-SA 4.0); see [dictionaries/slang_ar-SOURCES.md](dictionaries/slang_ar-SOURCES.md) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `arabizislang_en.dict` | English (with Arabizi) | the same in Arabizi (zeb, kos, sharmota, 3ayzak, ba7ebek …, 403 words, 326 bigrams), loads wherever `arabizi_en.dict` loads | a list written for this app; see [dictionaries/slang_ar-SOURCES.md](dictionaries/slang_ar-SOURCES.md) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `emoji_en.dict` | English | emoji suggestions and emoji search | [aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries) (`emoji_cldr_signal_dictionaries`) | Unicode License v3 (CLDR) and AGPL-3.0 (Signal) |
| `emoji_ar.dict` | Arabic | emoji suggestions and emoji search | same | Unicode License v3 (CLDR) and AGPL-3.0 (Signal) |

The files are unchanged copies, only renamed to `<type>_<language>.dict`, except `slang_en.dict`, `slang_ar.dict` and
`arabizislang_en.dict`, which are built with the app's own dictionary writer from the word lists described in their
sources files.
The sources of the dialect word lists are listed in the README of the dialects project.
The add-on dictionaries (all but `main` and `emoji`) can be turned off per language in Settings > Dictionaries >
(language) > Built-in add-on dictionaries.

# Emoji font in the app

`app/src/main/assets/fonts/NotoColorEmoji.ttf` is Noto Color Emoji from
[googlefonts/noto-emoji](https://github.com/googlefonts/noto-emoji) (`2D/fonts/NotoColorEmoji.ttf`,
commit `99701e07d3d1fe1bdbcdb14964547f0fd592966f`), unchanged, under the
[SIL Open Font License 1.1](app/src/main/assets/fonts/NotoColorEmoji-LICENSE.txt).
It is only used to draw emojis on the keyboard; it can be turned off in Appearance settings.

# Grammar check in the app

`app/src/main/jniLibs/*/libharper_android.so` is [Harper](https://github.com/automattic/harper) 3.2.0
(`harper-core`, Apache-2.0, by Automattic and the Harper contributors) with a small JNI bridge in `harper-android/`,
built with `harper-android/build.sh`. It checks spelling and grammar on the phone; no text leaves the device.
The words in `app/src/main/assets/writing/allowed_words.txt` (from `slang_en`) are never marked as misspelled.

# Voice typing in the app

`app/src/main/jniLibs/arm64-v8a/libwhisper_jni.so` and `libwhisper_jni_fp16.so` are
[whisper.cpp](https://github.com/ggml-org/whisper.cpp) v1.9.6 with ggml (MIT, by Georgi Gerganov and the
whisper.cpp and ggml contributors) and a small JNI bridge in `whisper-android/`, built with `whisper-android/build.sh`.
The speech models are not in the app: the user downloads them in the settings from
[ggerganov/whisper.cpp on Hugging Face](https://huggingface.co/ggerganov/whisper.cpp) (MIT). They are OpenAI's
Whisper models (MIT) converted to the ggml format. Speech is turned into text on the phone; no audio leaves the device.
