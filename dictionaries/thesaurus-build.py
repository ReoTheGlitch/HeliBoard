#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Build app/src/main/assets/writing/thesaurus.txt (see dictionaries/thesaurus-SOURCES.md).

Output: UTF-8, one line per head word, `head|syn1,syn2,...`, sorted by head (plain code point order).

Inputs (build time only, nothing but the generated text ships in the app):
  - WordNet 3.0 (Princeton, WordNet licence), the NLTK `wordnet` corpus package
    (nltk_data/corpora/wordnet.zip, sha256 cbda5ea6eef7f36a97a43d4a75f85e07fccbb4f23657d27b4ccbc93e2646ab59)
  - wordfreq 3.1.1 (PyPI, data CC BY-SA 4.0): head word list and zipf filter
  - lemminflect 0.2.3 (PyPI, MIT): inflecting synonyms to the head's form (said -> whispered)
  - nltk 3.10.4 (PyPI, Apache-2.0): WordNet reader
  - CURATED below: fiction / roleplay / adult synonym groups written for this project

Usage:
  python3 -m venv venv && ./venv/bin/pip install wordfreq==3.1.1 nltk==3.10.4 lemminflect==0.2.3
  NLTK_ALLOW_PROXIED_URLOPEN=1 ./venv/bin/python -I -c "import nltk; nltk.download('wordnet', download_dir='nltk_data')"
  ./venv/bin/python -I dictionaries/thesaurus-build.py nltk_data/corpora/wordnet app/src/main/assets/writing/thesaurus.txt
"""
import re
import sys
from collections import defaultdict

from lemminflect import getAllInflections, getInflection
from nltk.corpus.reader.wordnet import WordNetCorpusReader
from wordfreq import top_n_list, zipf_frequency

TOP_N = 50000          # candidate head words (wordfreq English, most frequent first); ~25k end up with synonyms
MAX_SYNS = 12
MIN_ZIPF = 2.5         # WordNet synonyms must be at least this frequent
MIN_ZIPF_PHRASE_WORD = 4.0  # each word of a two-word WordNet phrase
MIN_ZIPF_INFLECTED_CURATED = 1.5  # generated inflections of curated words (kills "mewled"-style junk)
MIN_POS_SHARE = 0.15   # skip a part of speech the head is rarely used as (SemCor counts)
MIN_REL_SCORE = 0.1    # skip synonyms scoring under 10% of the head's best synonym (rare senses)
MIN_ABS_SCORE = 0.02   # and under 2% of the total sense weight ("dog" -> "frankfurter")
WORD_RE = re.compile(r"^[a-z][a-z-]*[a-z]$")  # no apostrophes: drops possessives and e'er-style forms

# ---------------------------------------------------------------------------------------------
# Curated groups, written for this project. Format: `<pos> head: syn, syn, ...`
#   v = verb (inflections VBD/VBG/VBZ are generated: moan -> moaned/moaning/moans)
#   n = noun (plural generated), a/r/x = no inflection.
# Curated synonyms come first, then WordNet's. Adults only; nothing involving minors.
# ---------------------------------------------------------------------------------------------
CURATED = """
# --- dialogue tags and speech
v say: whisper, murmur, breathe, purr, growl, moan, gasp, hiss, tease, reply, mutter, add
v reply: answer, respond, retort, counter, return, say
v ask: inquire, question, beg, plead, request, demand, wonder
v answer: reply, respond, retort, counter
v tell: inform, say, explain, assure, warn, remind
v whisper: murmur, breathe, mutter, mumble, hiss, purr, say
v murmur: whisper, mutter, mumble, hum, breathe, purr
v mutter: mumble, murmur, grumble, whisper
v shout: yell, scream, bellow, holler, roar, cry, call
v yell: shout, scream, bellow, holler, roar
v scream: shriek, cry out, yell, wail, howl, screech, shout
v growl: snarl, rumble, grunt, snap, purr
v purr: hum, coo, murmur, whisper
v hiss: whisper, snap, spit, snarl
v tease: taunt, torment, toy with, provoke, tempt, mock
v beg: plead, implore, beseech, ask
v laugh: chuckle, giggle, snicker, chortle, cackle, snort
v giggle: laugh, titter, chuckle, snicker
v cry: weep, sob, wail, bawl, whimper
v sob: weep, cry, wail, whimper
# --- sounds of pleasure
v moan: groan, whimper, gasp, whine, mewl, cry out, keen, sob, sigh, pant
n moan: groan, whimper, gasp, whine, sigh, cry
v groan: moan, grunt, growl, whimper, sigh
v whimper: whine, mewl, moan, sob, plead, keen
v whine: whimper, mewl, moan, complain
v gasp: pant, moan, wheeze, choke, gulp, breathe
v pant: gasp, puff, huff, wheeze, breathe
v sigh: exhale, breathe, groan, moan
v breathe: inhale, exhale, pant, gasp, sigh
v grunt: groan, growl, snort, huff
# --- looking and face
v look: gaze, stare, glance, peek, eye, glare, peer, watch, study, observe
n look: gaze, stare, glance, peek, glimpse, expression
v gaze: stare, look, gape, gawk, ogle, eye
v stare: gaze, gape, glare, gawk, ogle, look
v glance: peek, peep, glimpse, look, flick
v peek: peep, glance, peer, sneak a look
v glare: scowl, frown, stare, glower
v watch: observe, eye, study, regard, view, follow
v see: notice, spot, glimpse, observe, witness, spy, catch
v notice: see, spot, observe, note, sense
v smile: grin, smirk, beam, simper
n smile: grin, smirk, beam
v grin: smile, smirk, beam, leer
v smirk: grin, smile, sneer, leer
v frown: scowl, grimace, pout, glare
v nod: bob, dip, agree
v blush: flush, redden, color
v wink: blink, flutter, signal
# --- moving
v walk: stroll, saunter, strut, stride, amble, wander, pace, march, trudge, stalk, sashay, step
v run: sprint, dash, race, rush, bolt, hurry, jog, flee
v turn: spin, twist, swivel, pivot, rotate, whirl, wheel, face
v move: shift, stir, budge, slide, edge, step
v sit: perch, settle, rest, plop, lounge, sprawl
v stand: rise, get up, straighten
v lie: lounge, sprawl, recline, rest
v lean: tilt, incline, bend, rest, slouch
v kneel: crouch, bow, bend
v shake: tremble, quiver, shiver, quake, shudder
v tremble: quiver, shake, shiver, shudder, quake
v shiver: shudder, tremble, quiver, shake
v shudder: shiver, tremble, quiver, shake
v go: head, leave, move, travel, proceed
v come: arrive, approach, climax, cum, finish
v leave: go, depart, exit, quit, abandon
v enter: penetrate, step into, invade
v open: unlock, unfasten, part, spread
v spread: part, open, splay, stretch, widen
v pull: tug, yank, drag, draw, haul, jerk
v push: shove, press, force, thrust, nudge, drive
v reach: stretch, extend, grasp
v start: begin, commence, launch
v stop: halt, cease, quit, pause, freeze
# --- touching
v touch: stroke, caress, fondle, grope, rub, brush, graze, feel, handle, pet, trace
n touch: caress, stroke, brush, graze, contact, feel
v stroke: caress, rub, pet, fondle, touch, trace, pump
v caress: stroke, fondle, touch, pet, cuddle, brush
v fondle: caress, stroke, grope, touch, pet
v grope: fondle, paw, feel, touch, grab
v rub: stroke, massage, knead, caress, grind
v kiss: peck, smooch, make out, snog, nuzzle
n kiss: peck, smooch, snog
v hug: embrace, cuddle, squeeze, hold, clasp
v cuddle: snuggle, hug, nuzzle, embrace, spoon
v hold: grip, clutch, cradle, embrace, clasp, keep
v grab: grip, seize, clutch, grasp, snatch, catch
v grip: grasp, clutch, hold, clench, squeeze, seize
v squeeze: grip, clench, press, pinch, crush, knead
v bite: nip, nibble, chomp, gnaw
v suck: lick, taste, devour, slurp, draw, mouth
v lick: lap, taste, suck, tongue, flick, trace
v taste: savor, sample, lick, sip, relish
v devour: consume, feast on, ravish, eat, gobble
v swallow: gulp, down, take
v feel: sense, notice, experience, touch, perceive
# --- sex
v thrust: pound, slam, drive, plunge, buck, grind, push, ram, rock, pump
v pound: hammer, slam, thrust, drive, ram, pummel, batter
v slam: crash, smash, thrust, ram, bang, pound
v grind: rub, roll, rock, press, gyrate
v ride: straddle, bounce, rock, mount
v plunge: sink, thrust, drive, dive, bury
v buck: thrust, jerk, arch, rock, writhe
v writhe: squirm, wriggle, twist, thrash, arch
v squirm: writhe, wriggle, fidget, twist
v arch: bow, curve, bend, buck
v fuck: screw, bang, pound, nail, shag, take, ravish, ride
v screw: fuck, bang, shag, nail
v fill: stuff, pack, cram, stretch, plug
v throb: pulse, pound, ache, beat, pulsate, twitch
v ache: throb, hurt, burn, pulse, long, yearn
v cum: come, climax, finish, release, orgasm, explode, burst
x cumming: coming, climaxing, finishing, releasing, orgasming
x came: climaxed, finished, released, arrived
n orgasm: climax, release, peak, finish, bliss
n climax: orgasm, release, peak, finish
v climax: come, cum, finish, peak, orgasm
n cum: come, seed, load, release, cream
n cock: dick, shaft, length, member, manhood, erection, hardness, girth
n dick: cock, shaft, length, member, manhood, erection
n shaft: length, cock, member, girth
n member: cock, shaft, manhood, length
x manhood: cock, member, shaft, length, erection
n erection: hard-on, boner, stiffness, hardness, arousal
n boner: erection, hard-on, stiffy, hardness
n pussy: cunt, slit, folds, entrance, core, sex, heat, mound, lips
n cunt: pussy, slit, folds, entrance, core, sex
n slit: folds, entrance, opening, pussy, cleft
x folds: lips, petals, slit, entrance
n clit: clitoris, nub, bud, pearl, button
n tit: breast, boob, nipple
x tits: breasts, boobs, chest, rack, bust, curves
n breast: tit, boob, chest, bust, mound
x breasts: tits, boobs, chest, bust, curves, mounds
n boob: breast, tit, chest
x boobs: tits, breasts, chest, rack, bust
n nipple: nub, peak, bud, tip, teat
n chest: breasts, bust, torso, pecs, front
n ass: butt, backside, rear, behind, bottom, booty, rump, cheeks, derriere, arse
n butt: ass, backside, rear, behind, bottom, booty, rump
n backside: ass, butt, rear, behind, bottom
n booty: ass, butt, backside, rear, bottom
x cheeks: buttocks, ass, rear, globes
x balls: testicles, nuts, sack
a wet: soaked, dripping, drenched, slick, damp, moist, soaking, sodden
a soaked: drenched, dripping, wet, sodden, soaking
a dripping: soaked, drenched, wet, soaking, leaking
a slick: slippery, wet, glistening, smooth
a hard: rigid, stiff, throbbing, firm, solid, erect, tough, difficult
a stiff: rigid, hard, firm, tense, taut, erect
a throbbing: pulsing, aching, pounding, swollen
a horny: aroused, needy, randy, lustful, frisky, hot
a aroused: horny, excited, turned on, hot, needy
a naked: nude, bare, undressed, unclothed, stripped
a needy: desperate, eager, hungry, aching, wanting
a tight: snug, firm, taut, clenched, narrow
n desire: lust, longing, craving, hunger, yearning, need, want, passion, heat
n lust: desire, craving, hunger, passion, heat
n pleasure: bliss, delight, ecstasy, joy, rapture
n pain: ache, agony, hurt, sting, soreness
n lover: partner, sweetheart, darling, beau, mate
# --- wanting, thinking, feeling
v want: crave, desire, need, long for, wish, ache for, yearn for, hunger for
v need: require, want, crave
v like: enjoy, adore, love, fancy
v love: adore, cherish, worship, treasure, crave
v hate: loathe, despise, detest, resent
v think: believe, suppose, reckon, figure, wonder, consider, ponder
v know: realize, understand, sense, recognize
v try: attempt, strive, struggle
v get: obtain, grab, receive, fetch, gain
v take: grab, seize, accept, claim, carry
v put: place, set, lay, rest
v smell: sniff, scent, inhale
# --- adverbs writers overuse
r very: extremely, really, incredibly, truly, deeply, terribly, awfully, so, highly
r really: truly, genuinely, actually, very, seriously, honestly
r just: only, simply, merely, barely, exactly, precisely
r suddenly: abruptly, unexpectedly, without warning, instantly, sharply
r slowly: gradually, gently, leisurely, unhurriedly, lazily
r quickly: swiftly, rapidly, fast, hastily, briskly, hurriedly
r softly: gently, quietly, tenderly, lightly
r gently: softly, tenderly, lightly, carefully, delicately
r quietly: softly, silently, calmly
r finally: at last, eventually, ultimately
r almost: nearly, practically, virtually
r actually: really, truly, in fact
r completely: totally, entirely, fully, utterly, wholly
r immediately: instantly, at once, right away, promptly
r totally: completely, entirely, fully, utterly
# --- adjectives
a beautiful: gorgeous, stunning, hot, sexy, lovely, pretty, attractive, breathtaking, exquisite, radiant
a gorgeous: stunning, beautiful, lovely, hot, sexy, ravishing
a pretty: lovely, cute, attractive, beautiful, fair
a sexy: hot, seductive, alluring, sultry, steamy, sensual, desirable
a hot: sexy, steamy, burning, scorching, sultry, heated, warm
a handsome: attractive, good-looking, dashing, gorgeous, hot, striking
a cute: adorable, sweet, lovely, charming, pretty
a big: large, huge, massive, enormous, thick, giant, hefty, sizable
a huge: massive, enormous, giant, immense, colossal, vast, gigantic
a small: tiny, little, petite, slight, compact, modest
a soft: gentle, tender, smooth, silky, plush, delicate, supple, velvety
a warm: hot, heated, toasty, balmy, cozy, tender
a good: great, fine, nice, excellent, wonderful, decent, solid
a bad: awful, terrible, poor, rotten, nasty, dreadful, wicked
a nice: pleasant, lovely, kind, sweet, good, delightful
a happy: glad, pleased, joyful, cheerful, delighted, content, elated, thrilled
a sad: unhappy, sorrowful, gloomy, glum, heartbroken, miserable, blue
a angry: furious, mad, livid, irate, enraged, fuming, cross
a scared: afraid, frightened, terrified, fearful, nervous, spooked
a nervous: anxious, uneasy, jittery, jumpy, edgy, tense, restless
a tired: exhausted, weary, sleepy, drained, worn out, spent
a shy: timid, bashful, coy, reserved, sheepish
a eager: keen, hungry, desperate, impatient, avid, willing
a desperate: needy, frantic, eager, hungry, aching
a dark: dim, shadowy, gloomy, murky, black, unlit
a cold: chilly, icy, freezing, frosty, cool, aloof
a strong: powerful, mighty, sturdy, muscular, tough, solid
a thick: dense, heavy, chunky, broad, hefty, girthy
a rough: harsh, coarse, hard, brutal, rugged
a gentle: soft, tender, kind, mild, careful
a smooth: silky, sleek, soft, even, velvety
a quiet: silent, hushed, soft, still, calm
a loud: noisy, booming, deafening, thunderous
a weird: strange, odd, bizarre, peculiar, unusual
a interesting: fascinating, intriguing, compelling, curious
a funny: amusing, hilarious, comical, witty
a red: crimson, scarlet, flushed, rosy, ruby
# --- nouns
n face: features, expression, countenance, visage
n body: form, frame, figure, physique, curves
n hand: palm, fingers, fist, grip
x lips: mouth, pout
n mouth: lips, tongue, jaw
n hair: locks, curls, tresses, mane, strands
n voice: tone, words, murmur
n heart: pulse, heartbeat, chest, soul
n moment: instant, second, minute, beat, heartbeat
n man: guy, gentleman, male, fellow, dude
n woman: lady, female, gal, dame
n friend: buddy, pal, mate, companion, ally
n room: chamber, space, quarters
n thing: object, item, stuff, matter
"""

POS_TAGS = {'v': ['VBD', 'VBG', 'VBZ', 'VBN'], 'n': ['NNS']}
UPOS = {'n': 'NOUN', 'v': 'VERB', 'a': 'ADJ', 's': 'ADJ', 'r': 'ADV'}


def zipf(w):
    return zipf_frequency(w, 'en')


def inflect(word, tag):
    """Inflect a word or phrase (first word) to a Penn tag; None if lemminflect has nothing."""
    parts = word.split(' ')
    i = len(parts) - 1 if tag.startswith('NN') else 0  # "white meat" -> "white meats", "cry out" -> "cried out"
    res = getInflection(parts[i], tag)
    if not res:
        return None
    parts[i] = res[0]
    return ' '.join(parts)


def parse_curated():
    """head -> ordered list of synonyms, including generated inflected heads."""
    out = defaultdict(list)
    explicit = set()
    entries = []
    for line in CURATED.splitlines():
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        pos, rest = line.split(' ', 1)
        head, syns = rest.split(':', 1)
        head = head.strip()
        syns = [s.strip() for s in syns.split(',') if s.strip()]
        entries.append((pos, head, syns))
        explicit.add(head)
    for pos, head, syns in entries:
        out[head].extend(syns)
    for pos, head, syns in entries:
        for tag in POS_TAGS.get(pos, []):
            ih = inflect(head, tag)
            if not ih or ih == head or ih in explicit or zipf(ih) < MIN_ZIPF_INFLECTED_CURATED:
                continue
            for s in syns:
                isyn = inflect(s, tag)
                if isyn and isyn != ih and zipf(isyn) >= MIN_ZIPF_INFLECTED_CURATED:
                    out[ih].append(isyn)
    return out


def ok_wordnet_syn(name):
    """Accept a WordNet lemma name (already with spaces) as a displayed synonym."""
    if name != name.lower() or any(c.isdigit() or c in './' for c in name):
        return False
    parts = name.split(' ')
    if len(parts) == 1:
        return bool(WORD_RE.match(name)) and zipf(name) >= MIN_ZIPF
    if len(parts) == 2:
        return all(WORD_RE.match(p) and zipf(p) >= MIN_ZIPF_PHRASE_WORD for p in parts)
    return False


def same_stem(syn, head, base):
    """Drop "visible light" / "lightly" for "light": synonyms built on the head word itself."""
    for tok in re.split(r"[ -]", syn):
        for w in (head, base):
            if tok == w or (len(tok) >= 3 and len(w) >= 3 and (tok.startswith(w) or w.startswith(tok))):
                return True
    return False


def head_forms(wn, head):
    """[(pos, base lemma, penn tag or None)] for every POS WordNet knows the head in."""
    res = []
    for pos in 'nvar':
        for base in wn._morphy(head, pos):
            if base == head:
                res.append((pos, base, None))
                continue
            infl = getAllInflections(base, upos=UPOS[pos])
            tags = [t for t, forms in infl.items() if head in forms]
            # prefer simple past over participle, plural over anything else
            for pref in ('VBD', 'VBG', 'VBZ', 'VBN', 'NNS'):
                if pref in tags:
                    res.append((pos, base, pref))
                    break
    return res


def wordnet_syns(wn, head):
    forms = head_forms(wn, head)
    if not forms:
        return []
    # how much the head is used in each POS (SemCor counts), to put same-POS synonyms first
    pos_count = defaultdict(float)
    per_form = []
    for pos, base, tag in forms:
        synsets = wn.synsets(base, pos=pos)
        if pos == 'a':  # 'a' also returns satellites in nltk
            pass
        weighted = []
        total = 0
        for i, ss in enumerate(synsets):
            c = sum(l.count() for l in ss.lemmas() if l.name().lower() == base)
            total += c
            weighted.append((ss, (c + 0.5) / (i + 1) ** 0.8))
        pos_key = 'a' if pos in 'as' else pos
        pos_count[pos_key] += total + 0.1 + (0.05 if tag is None else 0)
        per_form.append((pos_key, base, tag, weighted))
    best_pos = max(pos_count, key=pos_count.get)
    scores = defaultdict(float)
    for pos_key, base, tag, weighted in per_form:
        if pos_count[pos_key] < MIN_POS_SHARE * pos_count[best_pos]:
            continue  # "dog" the verb, "whispered" the adjective
        pos_factor = 1.0 if pos_key == best_pos else 0.35
        norm = sum(w for _, w in weighted) or 1
        for rank, (ss, w) in enumerate(weighted):
            w = w / norm * pos_factor
            cands = [(l, 1.0) for l in ss.lemmas()]
            if pos_key == 'a':
                for sim in ss.similar_tos():
                    cands += [(l, 0.5) for l in sim.lemmas()]
            if pos_key == 'v' and rank < 2:  # troponyms: ways of doing it (walk -> stroll)
                for hypo in ss.hyponyms():
                    cands += [(l, 0.25) for l in hypo.lemmas()]
            for lemma, f in cands:
                name = lemma.name().replace('_', ' ')
                if name.lower() == base:
                    continue
                if tag:
                    name = inflect(name, tag)
                    if not name:
                        continue
                if name == head or same_stem(name, head, base) or not ok_wordnet_syn(name):
                    continue
                bonus = 1 + 0.1 * min(lemma.count(), 10) + 0.08 * zipf(name.split(' ')[0])
                if ' ' in name:
                    bonus *= 0.4
                scores[name] += w * f * bonus
    if not scores:
        return []
    top = max(scores.values())
    ranked = sorted(scores.items(), key=lambda kv: -kv[1])
    bases = {b for _, b, _ in forms}
    return [s for s, v in ranked if v >= MIN_REL_SCORE * top and v >= MIN_ABS_SCORE and s not in bases]


def main():
    wn_dir, out_path = sys.argv[1], sys.argv[2]
    import os
    import nltk
    # nltk >= 3.9 only reads corpora below a directory on nltk.data.path
    nltk.data.path.append(os.path.dirname(os.path.dirname(os.path.abspath(wn_dir))))
    wn = WordNetCorpusReader(os.path.abspath(wn_dir), None)
    curated = parse_curated()
    heads = [w for w in top_n_list('en', TOP_N) if WORD_RE.match(w)]
    heads = list(dict.fromkeys(heads + list(curated)))
    lines = {}
    n_cur = 0
    for head in heads:
        merged = []
        seen = {head}
        for s in curated.get(head, []) + wordnet_syns(wn, head):
            if s not in seen:
                seen.add(s)
                merged.append(s)
        if merged:
            lines[head] = merged[:MAX_SYNS]
            n_cur += head in curated
    with open(out_path, 'w', encoding='utf-8', newline='\n') as f:
        for head in sorted(lines):
            f.write(head + '|' + ','.join(lines[head]) + '\n')
    n = len(lines)
    total = sum(len(v) for v in lines.values())
    print(f'heads={n} (with curated synonyms: {n_cur}) synonyms={total} avg={total / n:.2f}', file=sys.stderr)


if __name__ == '__main__':
    main()
