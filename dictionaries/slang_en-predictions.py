# Version 4 of slang_en.combined: more crude / sexting words and next-word predictions (bigrams).
# (version 3 added the first predictions, version 4 more forms, size words and degradation bigrams)
# Private use keyboard; the user asked for crude and sexual words. Adults only: nothing that
# involves or hints at minors (checked by BANNED below, the script stops if one gets in).
#
# usage: python3 slang_en-predictions.py slang_en.combined out.combined [out2.combined ...]
# (input: the version 2 or 3 file without emoji shortcuts; running it again on its own output gives the same
#  words and bigrams; run slang_en-emoji.py afterwards)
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
    """same mapping as slang_en-addon.py: f = 60 + (zipf - 1) * 140/6, clamped, at least `low`.
    wordfreq splits hyphenated words, so for them zipf - 1, capped at 3.5 (as in version 1)"""
    z = zipf_frequency(w, "en")
    if "-" in w and z: z = min(3.5, z - 1)
    return max(low, min(200, int(60 + (z - 1) * 140 / 6))) if z else low

def common_f(w):
    """plain everyday words that are only here as first / second word of a bigram: modest f"""
    return max(80, min(110 if len(w) == 1 else 120, f_of(w, 80)))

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
sluttish whorey woodie poundable screwable humpable bareback barebacking blowie beej seggs
smex sexytime sexytimes nooner facesit facesitting facesitter femdom findom dommy subbie switchy
painslut buttslut buttplay boobgasm nipplegasm gloryhole suckjob fucky-fucky nookie hussy
minx ballsac cockhole cockmeat cockshaft cocktip meatstick monstercock pecker peen pussyhole shlong todger
fuckstick fuckrod fuckpole circlejerk fapper fappable beanflicker shlick vaj
"""
# b) written for this app: inflections and compounds of sexting verbs and nouns
CURATED = """cocks cocksucking cockhead cockheads cockring cocktease cockteasing cockhungry cockblock cockblocked
dicking dicked dickpic dicksuck dickhungry pussies pussyjuice cunts tits titfuck titty titties boobies
assfuck assfucked assfucking assplay assholes buttholes arsehole arse
cums cummed cumshots cumsluts cumdumps cumface cumming cumhungry cumthirsty cumplay
creampies creampied deepthroats deepthroated deepthroating
facefucked facefucking facefucks throatfuck throatfucked throatfucking throatfucks
fingerbanged fingerbanging fucktoys fuckin fuckin' fuckboys fuckbuddies fuckbuddy fuckability fucker fuckers
breedable knotting knotted squirts squirted squirting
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
breeds breeder breeding
manhood penis labia erotica smut hardcore softcore camgirl camboy nads willy wang
"""

# d) version 4, written for this app: more forms of the insults and crude words used in sexting
#    (plurals, -y / -er / -ing forms, compounds), size words and kink words. All flagged.
CURATED4 = """bimbos bimbofied bimbofy bimbofication cumwhore cumwhores pussydrunk dickdrunk fuckdrunk
slutwife slutwives slutface slutbag slutted sluttiness bitchass bitchier bitchiest bitching bitchin
cunty skankier skankiest thottie thotty milfy cumbuckets cumrags cumholes cumloads cumsoaked
fuckdolls fucksluts cocksleeves cocksluts cockwhores cumdrunk cockdrunk gaping gape gaped gapes
spitroasting rawdog rawdogged rawdogging rawdogs barebacked bust busted busting ahegao cockwarmed
dickdown analslut analsluts buttfuck buttfucked buttfucking throatpie throatpies facefucker
hotwives hotwifed cuckolds cucks freeuse free-use cnc edgeplay sizequeen size-queen
boobjobs titjobs orgasming gangbanging breedable bred fuckhole fuckholes creampied gagging gagged
throatfuck facefuck cockslut cockwhore cumslut cumsluts cumdump cumdumps fucktoy fucktoys
sluts slutty sluttier bitches bitchy whores whorish whoring cunts hoes skanks skanky thots milfs
"""
# e) version 4, plain words (size, comparison and kink words; bigram ends like "bigger than him")
PLAIN4 = """bigger biggest thicker thickest longer girthy girth inch inches hung massive larger largest fatter
swollen veiny loose looser than size better greedy needy stupid dumb cheap free lesbian lesbians
scissoring scissor tribbing overstimulated overstimulation impregnate impregnated pregnant drooling drool
slobber slobbering humiliate humiliated humiliating humiliation worshipped worshipping smother smothered
usable bull wife husband boyfriend girlfriend he's she's obedient helpless dirtier dirtiest filthier
filthiest nastier nastiest naughtier naughtiest
"""
# words taken out in version 4 at the user's request: no trans, futa or non-binary words in this dictionary
REMOVED = set("""tranny trannies troon troons shemale shemales ladyboy ladyboys sissygasm futa futanari""".split())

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

BIGRAMS2 = """
suckin: my your on it
lickin: my your
wrap: your my those them
lips: around on
mouth: on around
tongue: on in inside around deep
fingers: in inside deep
legs: open apart wide around up
around: my your me his
against: my your me
down: my your on her his
drip: down
load: in inside on deep down
hole: for
panties: off down
clothes: off
strip: for naked down
undress: me you for
watch: me you my your
watching: me you my your
scream: my your for
screaming: my your for
say: my your please it
call: me
be: my your good
such: a good dirty naughty
nasty: slut girl whore
filthy: slut whore girl
fat: cock dick ass tits load
juicy: pussy ass tits lips
pretty: pussy mouth face lips
perfect: tits ass pussy body mouth
warm: pussy mouth cum
soaking: wet
soaked: for
rock: hard
fully: inside
balls: deep
gimme: your that it
lemme: suck fuck taste see eat ride lick
gotta: have fuck taste
can: i you
can't: wait stop
don't: stop
stop: teasing
keep: going fucking sucking
pump: me my your her full
pumping: me my your
thrust: into inside
slam: me my your into
slamming: into
plow: me my your
railing: me my your
pounded: hard
railed: hard
bouncing: on
bounce: on
twerk: on
squeeze: my your
rub: my your it
play: with
playing: with
whip: me
collar: me
own: me
claim: me
mark: me
worship: my your
obey: me
kneel: for down
crawl: to
sext: me
talk: dirty
very: wet hard horny
really: wet hard horny
made: me
beautiful: pussy cock
tastes: so
feels: so
doggy: style
butt: plug
anal: sex
oral: sex
phone: sex
rough: sex
sex: with
have: sex you me
thinking: about
about: you your my
dreaming: about
fantasizing: about
hold: me you
mmm@230: yes so fuck baby daddy
ugh: fuck yes
holy: fuck
right: there now
now: please daddy baby
again: please daddy
more: please daddy
suck@245: my it your his her me dick cock on that them this off harder balls tits clit nipples
lick@240: my your it me her clean up off all every pussy clit cum ass
eat@240: my your her me out pussy ass it that this cum
my@245: dick cock pussy tits ass mouth face throat clit cum slut girl baby body cunt hole nipples boobs balls legs thighs hips lips tongue neck panties whore bitch toy pet princess booty hands fingers bed knees back love daddy king queen master mistress dildo vibrator wet hard big tight
your@245: cock dick pussy tits ass mouth cum slut face throat body hole clit balls lips tongue legs thighs hips hands fingers nipples boobs load whore bitch toy girl knees back hair panties booty cunt bed wet tight big hard pet
fuck@245: me you my her him yes it harder that this your them off up yeah deeper hard pussy ass mouth face throat
fucking@240: me you my your her him hard so hot good harder deep wet tight sexy slut whore bitch cum love pussy ass mouth face throat
cock@230: in into inside slut deep so is tastes feels and
dick@230: in into inside so is tastes feels and
pussy@230: is so juices lips for tastes feels and wet
ass@230: up in and so is cheeks
tits@230: and are bounce so
cum@245: inside in on for all deep together with now again so hard down everywhere already
come@225: here inside over on for closer
need@235: you it your more to me that this cock dick inside
want@235: you to your it me more that my him her inside
yes@235: daddy please baby sir mistress master yes right more
please@240: daddy fuck cum let don't more harder baby sir mommy mistress master use
hot@230: pussy cum body ass and sex
dirty@235: slut girl whore talk boy mind
horny@235: for slut and as
breed@240: me my your her you
on@215: your my top knees all me it his her display
in@210: my your me her
"""

# version 4: degradation, size and more sexting predictions
BIGRAMS4 = """
dirty@240: slut whore bitch cumslut girl talk
filthy@235: slut whore cumslut bitch girl
nasty@235: slut whore bitch girl
stupid: slut whore bitch
dumb: slut whore bitch
cheap: whore slut
greedy: slut whore cumslut
needy: slut whore
desperate@235: slut whore for
horny@235: slut whore bitch for and as
good@240: girl boy slut whore bitch pet
bad@235: girl boy slut bitch
naughty@235: girl boy slut pet
such@235: a good dirty naughty slut whore
a@215: slut whore bitch good dirty
you're@240: such a so gonna my mine being
my@245: whore slut cock bitch cumslut cumdump fucktoy
your@245: whore slut bitch cumslut cumdump fucktoy
fuck@245: me you harder
harder@235: please daddy baby
cum@245: inside deep on in
deep@235: inside in throat
bigger@240: than
thicker@240: than
longer@235: than
better@235: than
larger: than
than@230: him your my me you that
size: queen
so@230: big thick deep full
breed: me
creampie: me
cumdump: for
cumslut: for
fucktoy: for
whore@230: for and like
slut@230: for and like
bitch: and for
his@235: cock dick bigger
he's@235: bigger so
watch: me him her
let@220: him me you
gape: me my your
gaping: pussy ass hole
stretch: me my your her out
stretched: out
drooling: for
free: use
use@225: me my your her
lesbian: sex
scissor: me
huge: cock dick
thick@235: cock dick thighs
hung: like
me@225: harder daddy baby please so like up your with in raw deeper good
you@215: dirty filthy slut whore bitch
him@220: fuck cum watch
take@225: him cock dick load
swallow@225: load cum
load@225: in inside
gag@225: on me
choke@225: on me
spread@225: open
knock@230: me you her up
knocked@230: up
pregnant: with
cream@230: in inside on
bareback: me
watching@225: him
bull@230: fucks fucking
husband@225: watches watching
inches@230: deep inside long thick
is@215: he it so your my
much@225: bigger better thicker deeper harder
way@225: bigger better thicker deeper
even@220: bigger harder deeper
biggest@235: cock dick
massive@235: cock dick load
fat@235: cock dick ass tits load
long@230: cock dick
breedable: pussy
fuckable: ass pussy mouth
loose@230: pussy hole
pathetic@230: cock dick bitch
lick@240: clean
clean: up
it@210: all deep harder in inside bitch slut whore
now@215: bitch slut whore
wreck@225: me my your her
fucked@215: up hard raw
cockslut: for
cumwhore: for
hotwife: and
slutty@235: girl wife whore bitch
sluts@225: like
whores@225: like
bitches@225: like love
dirty@240: cumdump fucktoy cocksleeve
filthy@235: cumdump fucktoy
worthless@235: slut whore bitch fucktoy
pathetic@230: slut whore
useless@230: slut whore
my@245: fuckdoll cocksleeve hotwife wife
your@245: fuckdoll cocksleeve wife husband
fucking@240: cumslut cumdump
take@225: every
every@225: inch drop load hole
drop: of
inch: of
all@210: of
of@210: it my your me cum
gonna@245: knock gape cream throatfuck facefuck
wanna@240: breed choke gag
make@225: me you my your her cum
making@225: me you cum
cumming@225: inside
in@210: front
front: of
watch@225: us
let@220: us
us@215: fuck
he@225: fucks fucked is cums came
she@225: fucks sucks licks rides
sucks@225: my your his her cock dick
rides@225: my your his cock dick
licks@225: my your her
like@215: a
wife@225: is
cuck@225: watch watching
squirt@225: everywhere
"""

# verbs that take an object: "<verb> me / you / my / your ..." (merged with the lists above, the
# higher weight wins)
OBJ_VERBS = """fuck pound rail use ruin destroy stretch fill breed choke spank tease touch kiss lick suck eat
ride grab squeeze rub stroke taste please worship tie bite slap pin hold watch bend spread pump wreck
claim own mark finger cuddle undress strip""".split()
OBJ_VERBS_ING = """fucking pounding railing using ruining stretching filling breeding choking spanking teasing
touching kissing licking sucking eating riding grabbing squeezing rubbing stroking tasting pleasing
worshipping biting slapping holding watching pumping fingering wrecking""".split()
OBJ_VERBS_PAST = """fucked pounded railed used ruined stretched filled bred choked spanked teased touched kissed
licked sucked ate rode grabbed squeezed rubbed stroked tasted bit slapped pinned held watched pumped
fingered wrecked claimed owned marked""".split()
BIGRAMS3 = "\n".join(
    [f"{v}@225: me you my your her him it them" for v in OBJ_VERBS] +
    [f"{v}@225: me you my your her him it them" for v in OBJ_VERBS_ING] +
    [f"{v}@215: me you my your her him" for v in OBJ_VERBS_PAST])

def parse_bigrams(text):
    table = {}
    for line in text.strip().splitlines():
        if not line.strip(): continue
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
        elif line.startswith("  bigram="): continue  # re-run on a version 3 file: bigrams are rebuilt
        elif line.strip(): raise SystemExit("unexpected line: " + line)
    before, before_off = len(words), sum(v[1] for v in words.values())
    added = {"wiktionary": 0, "curated": 0, "plain": 0, "bigram-words": 0}

    def check(w):
        if not WORD_RE.match(w): raise SystemExit("bad token: " + w)
        if BANNED.search(w): raise SystemExit("banned word: " + w)

    for w in REMOVED: words.pop(w, None)
    added["curated4"] = added["plain4"] = 0
    for src_name, text, crude in (("wiktionary", WIKT, True), ("curated", CURATED, True), ("plain", PLAIN, False),
                                  ("curated4", CURATED4, True), ("plain4", PLAIN4, False)):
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

    table = parse_bigrams(BIGRAMS + BIGRAMS2 + "\n" + BIGRAMS3 + "\n" + BIGRAMS4)
    for first, targets in table.items():
        for w in [first, *targets]:
            check(w)
            if w in REMOVED: raise SystemExit("removed word in a bigram: " + w)
            if w not in words:
                words[w] = [common_f(w), bool(CRUDE.search(w))]
                added["bigram-words"] += 1
    # bigram weight must be above the unigram f of the target, else it carries no information
    for first, targets in table.items():
        for t in targets:
            targets[t] = min(255, max(targets[t], words[t][0] + 10))

    date = int(time.time())
    new_header = re.sub(r"date=\d+", f"date={date}", header)
    new_header = re.sub(r"version=\d+", "version=4", new_header)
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
