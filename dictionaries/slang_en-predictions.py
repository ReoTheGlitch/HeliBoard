# Version 3 of slang_en.combined: more crude / sexting words and next-word predictions (bigrams).
# Private use keyboard; the user asked for crude and sexual words. Adults only: nothing that
# involves or hints at minors (checked by BANNED below, the script stops if one gets in).
#
# usage: python3 slang_en-predictions.py slang_en.combined out.combined [out2.combined ...]
# needs: wordfreq 3.1.1 (pip install wordfreq), data CC BY-SA 4.0
#
# Format (read by CombinedInputOutput.kt):
#  " word=X,f=N[,possibly_offensive=true]"   unigram, f 0..255
#  "  bigram=Y,f=M"                          after X, predict Y. M is 0..255 on the same scale as
#                                            unigram f; the binary dict stores it as 4 bits relative to
#                                            the unigram f of Y (16 steps between f(Y) and 255), so M
#                                            should be higher than f(Y). Y must be a word line too,
#                                            otherwise FusionDictionary adds it with f=0 and no flag.
import re, sys, time
from wordfreq import zipf_frequency

WORD_RE = re.compile(r"^[a-z][a-z'-]{0,23}$")
# nothing about minors, no incest, no bestiality, no rape words
BANNED = re.compile(r"teen|young|little|school|loli|shota|child|kid|minor|underage|jailbait|barely|preteen|"
                    r"daughter|son-|sister|brother|cest|incest|niece|nephew|puberty|diaper|infant|ageplay|"
                    r"rape|noncon|non-con|bestial|zoo|chickenhawk|necro|snuff|tiny|petite|virgin|innocent")
# crude roots: a word containing one of these is always flagged possibly_offensive
CRUDE = re.compile(r"fuck|cock|dick|cum|jizz|jism|pussy|pussies|cunt|twat|tits|titt|titf|titj|slut|whore|"
                   r"bitch|wank|jerkoff|jackoff|blowjob|handjob|rimjob|deepthroat|creampie|gangbang|bukkake|"
                   r"asshole|arse|butthole|boner|clit|dildo|buttplug|strapon|spunk|spooge|splooge|queef|"
                   r"schlong|nutsack|ballsack|horny|milf|dilf|thot|skank|nympho|cuck|teabag|boob|"
                   r"punani|poontang|quim|minge|shtup|precum|felch")
OFF = "possibly_offensive=true"

def f_of(w, low=95):
    """same mapping as slang_en-addon.py: f = 60 + (zipf - 1) * 140/6, clamped, at least `low`"""
    z = zipf_frequency(w, "en")
    return max(low, min(200, int(60 + (z - 1) * 140 / 6))) if z else low

def common_f(w):
    """plain everyday words that are only here as first / second word of a bigram: modest f"""
    return max(80, min(120, f_of(w, 80)))

# ---------------------------------------------------------------------------------------------
# 1. new crude / sexting words (all flagged possibly_offensive)
# a) reviewed picks from Wiktionary categories (CC BY-SA 4.0), fetched 2026-12-12 with the MediaWiki
#    API: Category:English vulgarities (complete, 3,990 titles), Category:en:Sex (1,152),
#    Category:en:BDSM (340), Category:en:Sexuality (265), Category:en:Genitalia (565),
#    Category:en:Masturbation (130), Category:en:Pornography (207). These returned no members (the
#    categories do not exist): English sexual slang, English mildly vulgar terms, en:Sexual acts,
#    en:Sexual positions. Only single lowercase tokens, reviewed by hand; slurs, -tard words,
#    incest, bestiality, rape and anything about minors were left out.
WIKT = """balls-deep wide-on well-hung hatefuck fisting spit-roast precum squirter swallower jism poon
poontang punani quim minge muff muffdiver queef queefing titjob titwank tittyfuck titfuck facefuck
mouthfuck fingerfuck fingerblast fingerbanger thighjob tugjob boobjob cumdump cumload cumhole
cumrag cumstain cumwhore cumbucket cumguzzler cumdrunk cockslut cocksleeve cockwhore cockwarm
cockwarming cock-drunk fuckdoll fuckhole fuckmeat fuckslut fuckfest fuckmachine fuckfriend
fuckslave manslut manwhore megaslut turboslut slutwhore pussylicker pussywhipped cuntlicker
clitlicker clitsucker dicksucker dicksucking cocklicker cocklicking ballsucker nutsack backshot
teabag teabagging rimmer pawg tiddy gangbanger blowbang eyefuck shtup spooge spaff schlonged
megadick dickride dickrider dickmatized cockteaser prickteaser permahard horniness unfuckable
sluttish whorey woody woodie poundable screwable humpable bareback barebacking blowie beej seggs
smex sexytime sexytimes nooner facesit facesitting facesitter femdom findom dommy subbie switchy
painslut buttslut buttplay boobgasm nipplegasm sissygasm gloryhole suckjob fucky-fucky nookie hussy
minx
"""
# b) written for this app: inflections and compounds of sexting verbs and nouns
CURATED = """cocks cocksucking cockhead cockheads cockring cocktease cockteasing cockhungry cockblock cockblocked
dicking dicked dickpic dicksuck dickhungry pussies pussyjuice cunts tits titfuck titty titties boobies
assfuck assfucked assfucking assplay assholes buttholes arsehole arse
cums cummed cumshots cumsluts cumdumps cumface cumming cumhungry cumthirsty cumplay
creampies creampied deepthroats deepthroated deepthroating
facefucked facefucking facefucks throatfuck throatfucked throatfucking throatfucks
fingerbanged fingerbanging fucktoys fuckin fuckin' fuckboys fuckbuddies fuckbuddy fuckability fucker fuckers
breeds breedable breeder breeding knotting knotted squirts squirted squirting
rimmed rimjobs blowjobs handjobs gangbanged gangbangs threesomes foursomes orgies
jizzing jizzes spunk spunked splooge nutted nutting boners stiffy stiffie
ballsack nutsacks clits clitty vajayjay cooter
jackoff jilling wanks sextoy sextoys strapons buttplugs dildoing
sluttier sluttiest slutting whored whoring hoeing horndogs
cuck cucked cuckold cuckolded cuckolding cuckquean hotwife hotwifing
teabagged noods nudies nudie bbw sexted sexter sexters
ballsdeep blueballs blue-balls hatefucked hatefucking skullfuck skullfucked fistfuck fisted spitroast spitroasted squirters jizm muffdiving titfucked titfucking mouthfucked mouthfucking fingerfucked fingerfucking fingerblasted footjob footjobs cumdumpster cockwarmer cockdrunk fuckholes backshots tiddies dickriding blowies titties
"""
# c) plain sexting words (anatomy, kink and action words that are not crude on their own): added
#    unflagged when missing; the main dictionary has most of them, here they mainly serve as bigram ends
PLAIN = """moaning moaned whimpering throbbing aching dripping soaked soaking drenched leaking pulsing
twitching trembling shaking clenching squeezing stroking stroked strokes rubbing rubbed grinding
thrusting pounding stretching stretched stuffed filling filled ruined wrecked used owned claimed marked
pinned tied gagged blindfolded spanked choked collared leashed edged denied begging pleading
panties thong lingerie stockings bra naked nipple nipples thighs hips lips tongue throat mouth
balls shaft tip load cream juices folds entrance hole holes cheeks booty bulge
sloppy messy wet wetter wettest harder deeper faster slower louder rougher tighter
submissive dominant brat bratty sub dom master mistress sir daddy mommy kitten princess pet toy
cunnilingus fellatio anilingus motorboat motorboating climaxing orgasmic afterglow aftercare
lovemaking foreplay kinky kink kinks vanilla switch striptease lapdance
manhood penis labia erotica smut hardcore softcore camgirl camboy nads willy wang
"""

# ---------------------------------------------------------------------------------------------
# 2. next-word predictions: "first: t1 t2 ..." in order of likelihood. "first@N:" sets the top weight
# (default 240); each following target gets 5 less, down to 175.
BIGRAMS = """
suck: my it your his her me dick cock on that them this off harder
sucking: my your his her on it dick cock that off
sucked: my your his her it me off dry
sucks: my your his her
lick: my your it me her clean up off all every
licking: my your her his it up
licked: my your her clean
eat: my your her me out pussy ass it that this cum
eating: my your her out pussy ass
ate: my your her out
my@245: dick cock pussy tits ass mouth face throat clit cum slut girl baby body cunt hole nipples boobs balls legs thighs hips lips tongue neck panties whore bitch toy pet princess booty hands fingers bed knees back love daddy king queen master mistress dildo vibrator wet hard big tight
your@245: cock dick pussy tits ass mouth cum slut face throat body hole clit balls lips tongue legs thighs hips hands fingers nipples boobs load whore bitch toy girl knees back hair panties booty cunt bed wet tight big hard pet
his: cock dick big hard thick huge balls cum face mouth tongue fingers hands load
her: pussy tits ass mouth throat face clit cunt legs thighs hips body hole lips tongue panties nipples boobs hair
their: cocks dicks pussies tits
fuck@245: me you my her him yes it harder that this your them off up yeah deeper hard
fucking: me you my your her him hard so hot good harder deep wet tight sexy slut whore bitch cum love
fucked: me you her him my your hard so up raw good senseless silly
fucks: me you my her him
fuckin: me you hard my your
fucker: and
cum@245: inside in on for all deep together with now again so hard down everywhere already
cumming: inside in on for so hard again now all with together
came: inside in on for so hard all
cums: inside in on for
so@230: wet hard deep tight good big close horny fucking hot sexy much bad badly full turned naughty dirty thick
i'm@245: so gonna cumming close wet hard horny going yours ready dripping soaked touching thinking naked begging aching your about
im@245: so gonna cumming close wet hard horny going yours ready dripping soaked touching thinking naked begging aching
i@220: want need wanna love can will gonna just miss crave can't
i'll@235: suck fuck cum eat ride make let be take fill lick
gonna@245: cum fuck make breed ruin take fill eat ride destroy suck use stretch wreck pound rail spank choke tie
wanna@240: fuck feel taste cum suck eat ride see touch lick kiss make be
want: you to your it me more that my him her
need: you it your more to me that this cock dick
ride: my your me it his that cock dick face
riding: my your me it his that cock dick face
rode: my your me his
spread: your my her them legs those wide open
spreading: your my her legs
bend: over me you her down
bent: over me you her down
on@215: your my top knees all me it his her display
harder@235: daddy please baby and faster deeper mommy
deeper@235: daddy please baby and harder inside
faster: daddy please baby and harder
please@240: daddy fuck cum let don't more harder baby sir mommy mistress master use
daddy@235: please fuck harder yes i'm i cock wants
mommy@235: please fuck harder yes i'm i
wet@235: pussy for and cunt hole lips panties already
wetter: for
hard@235: cock dick for and fuck as again inside
big@235: cock dick tits ass boobs booty fat hard load
tight@235: pussy ass hole cunt body grip
dripping: wet pussy cum for down all
choke: me you her him on my your
choking: me you her him on my your
spank: me you my your her
spanking: me you my your her
pull: my your her his out hair down
pulling: my your her out hair
kiss: me you my your her him all
kissing: me you my your her him all
touch: me you my your her him yourself myself it
touching: me you my your her him yourself myself
grab: my your her his ass tits hips hair
slide: it your my in inside into down
sit: on down here
sitting: on
take: it me you your my that this off all every
fill: me my your her up
filling: me my your her up
breed: me my your her you
breeding: me my your her you
moan: for my your louder
moaning: for my your
beg: for me
begging: for me
good@235: girl boy slut pet
dirty: slut girl whore talk boy mind
slut@230: for and like
whore: for and
bitch: and for
deep: inside in throat
inside: me you your my her
throat: fuck
bad: girl boy
naughty: girl boy pet slut
sexy: ass body girl
horny: for slut and as
hot: pussy cum body ass and
thick: cock cum thighs ass dick load
huge: cock dick tits load
cock: in into inside slut deep
dick: in into inside
pussy: is so juices lips for
ass: up in and
tits: and
open: up wide your my
come@225: here inside over on for
get: on in naked over down
lay: down back on
lie: down back on
put: it your my on in
stick: it your my in
shove: it your my in
stuff: me my your her
stretch: me my your her
use: me my your her
show: me you my your
send: me nudes pics
taste: my your so it
let@220: me you
make: me you my your
feel: so my your it me how
tell: me
like: that it this
you're@235: so gonna my mine such being
you@215: like want feel taste look make
look: so at
in@210: my your me her
into: my your me
up@210: my your against
all@210: over
over: my your me
with@210: my your me
for@225: me you daddy mommy my your
to@210: cum fuck me
and@210: suck fuck lick
let's: fuck
just: like fuck
yes@235: daddy please baby sir mistress master
oh@230: god fuck yes my
god: yes
ruin: me my your her
destroy: me my your her
pound: me my your her that this
pounding: me my your her
rail: me my your her
smash: that it
bang: me
hump: me my your
grind: on against
grinding: on against
stroke: it my your
stroking: it my your
jerk: off
jack: off
jerking: off
finger: me myself yourself my your her
fingering: me myself my your
tease: me you my your
teasing: me you my your
tie: me you up
tied: up
gag: me on
gagging: on for
swallow: it all my your every
spit: on in
slap: my your me
bite: my your me
biting: my your
squirt: for on all
squirting: for on all
knees: for
face: down
sloppy: blowjob head kiss
blow: me you
give: me you
blowjob: and
cumslut: for
babe@235: please i'm i
baby@235: please fuck i'm i
sir: please yes
master: please yes
mistress: please yes
naked: for and
nudes: please
miss: your you
crave: your
craving: your
hungry: for
thirsty: for
desperate: for
aching: for
throbbing: cock dick for
pinned: down
tied: up
making: me you
fill: me my your her up
creampie: me
facefuck: me
throatfuck: me
ruined: me
wrecked: me
deepthroat: your my it
gonna@245: cum fuck make breed
"""

def parse_bigrams(text):
    table = {}
    for line in text.strip().splitlines():
        head, _, rest = line.partition(":")
        m = re.match(r"^(\S+?)(?:@(\d+))?$", head.strip())
        first, top = m.group(1), int(m.group(2) or 240)
        targets = table.setdefault(first, {})
        for i, t in enumerate(rest.split()):
            f = max(175, top - 5 * i)
            if t == first: continue
            targets[t] = max(targets.get(t, 0), f)  # duplicates keep the higher weight
    return table

def main():
    src, outs = sys.argv[1], sys.argv[2:]
    lines = open(src, encoding="utf-8").read().splitlines()
    header = lines[0]
    assert header.startswith("dictionary=slang:en,"), header
    words = {}  # word -> [f, offensive]
    for line in lines[1:]:
        m = re.match(r"^ word=([^,]+),f=(\d+)(.*)$", line)
        if m: words[m.group(1)] = [int(m.group(2)), "possibly_offensive=true" in m.group(3)]
        elif line.strip(): raise SystemExit("unexpected line: " + line)
    before, before_off = len(words), sum(v[1] for v in words.values())
    added = {"wiktionary": 0, "curated": 0, "plain": 0, "bigram-words": 0}

    def check(w):
        if not WORD_RE.match(w): raise SystemExit("bad token: " + w)
        if BANNED.search(w): raise SystemExit("banned word: " + w)

    for src_name, text, crude in (("wiktionary", WIKT, True), ("curated", CURATED, True), ("plain", PLAIN, False)):
        for w in text.split():
            check(w)
            off = crude or bool(CRUDE.search(w))
            if w in words:
                if off: words[w][1] = True  # only ever add the flag, never remove it
                continue
            if not crude and zipf_frequency(w, "en") >= 3.0:
                f = common_f(w)  # common plain word, the main dictionary has it: modest f
            else:
                f = f_of(w)
            words[w] = [f, off]
            added[src_name] += 1

    table = parse_bigrams(BIGRAMS)
    for first, targets in table.items():
        for w in [first, *targets]:
            check(w)
            if w not in words:
                words[w] = [common_f(w), bool(CRUDE.search(w))]
                added["bigram-words"] += 1
    # bigram weight must be above the unigram f of the target, else it carries no information
    for first, targets in table.items():
        for t in targets:
            targets[t] = min(255, max(targets[t], words[t][0] + 10))

    date = int(time.time())
    new_header = re.sub(r"date=\d+", f"date={date}", header)
    new_header = re.sub(r"version=\d+", "version=3", new_header)
    out = [new_header]
    for w, (f, off) in sorted(words.items(), key=lambda x: (-x[1][0], x[0])):
        out.append(f" word={w},f={f}" + (",possibly_offensive=true" if off else ""))
        for t, bf in sorted(table.get(w, {}).items(), key=lambda x: (-x[1], x[0])):
            out.append(f"  bigram={t},f={bf}")
    text = "\n".join(out) + "\n"
    for o in outs:
        with open(o, "w", encoding="utf-8") as fh: fh.write(text)
    nb = sum(len(t) for t in table.values())
    print(f"words {before} -> {len(words)} (offensive {before_off} -> {sum(v[1] for v in words.values())}); "
          f"added {added}; bigram first words {len(table)}, bigrams {nb}")

if __name__ == "__main__":
    main()
