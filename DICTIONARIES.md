# Dictionaries in the app

Besides the dictionaries that come with HeliBoard, these are in `app/src/main/assets/dicts`:

| File | Language | What | Source | License |
|---|---|---|---|---|
| `main_ar.dict` | Arabic | standard Arabic words, by Rafail Mastoras | [aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries) (`dictionaries/main_ar.dict`) | Apache-2.0 ([aosp-dictionary-tools](https://github.com/remi0s/aosp-dictionary-tools)) |
| `dialects_ar.dict` | Arabic | Egyptian, Gulf and Levantine words | [arabic-dialects-arabizi-3amiya-dictionary](https://github.com/moh654456/arabic-dialects-arabizi-3amiya-dictionary) (`heliboard_arabic_dialects.dict`) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `arabizi_en.dict` | English | Arabizi / Franco (Arabic in Latin letters) | same (`heliboard_arabizi.dict`) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `emoji_en.dict` | English | emoji suggestions and emoji search | [aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries) (`emoji_cldr_signal_dictionaries`) | Unicode License v3 (CLDR) and AGPL-3.0 (Signal) |
| `emoji_ar.dict` | Arabic | emoji suggestions and emoji search | same | Unicode License v3 (CLDR) and AGPL-3.0 (Signal) |

The files are unchanged copies, only renamed to `<type>_<language>.dict`.
The sources of the dialect word lists are listed in the README of the dialects project.

# Emoji font in the app

`app/src/main/assets/fonts/NotoColorEmoji.ttf` is Noto Color Emoji from
[googlefonts/noto-emoji](https://github.com/googlefonts/noto-emoji) (`2D/fonts/NotoColorEmoji.ttf`,
commit `99701e07d3d1fe1bdbcdb14964547f0fd592966f`), unchanged, under the
[SIL Open Font License 1.1](app/src/main/assets/fonts/NotoColorEmoji-LICENSE.txt).
It is only used to draw emojis on the keyboard; it can be turned off in Appearance settings.
