# adds slurs and sexting words to slang_en.combined (private use keyboard, the user asked for them)
import re, sys
from wordfreq import zipf_frequency
src, out = sys.argv[1], sys.argv[2]
SLURS = """nigger niggers nigga niggas niggaz nigguh niggah nig nigs negro negroes coon coons spic spics spick wetback wetbacks
chink chinks gook gooks jap japs kike kikes yid yids raghead ragheads towelhead towelheads sandnigger paki pakis wog wogs
dago dagos wop wops gyp gyppo pikey pikeys kraut krauts beaner beaners cracker crackers honky honkies gringo gringos
redskin redskins injun squaw zipperhead slant slants camel-jockey mick micks polack polacks hymie chigga
faggot faggots fag fags faggy faggotry dyke dykes lesbo lesbos homo homos tranny trannies troon troons shemale shemales
ladyboy ladyboys poofter poofters poof poofs pansy batty-boy bum-boy queer queers sissy
retard retards retarded tard tards fucktard fucktards spaz spazz spastic mong mongs mongoloid cripple cripples gimp gimps midget midgets
autist window-licker sodomite kys jeet jeets""".split()
SEXT = """sext sexts sexting sexted sexy sexier sexiest horny hornier horniest hornyy thirsty nudes nude naked nakey
dick dicks dickpic dickpics cock cocks cocky cocksucker cocksuckers dong schlong boner boners hardon hard-on bulge
pussy pussies puss cunt cunts clit clitoris twat twats coochie cooch kitty snatch vag vagina vulva
tits titty titties boobs boobies boob nipples nipple knockers jugs rack
ass asses booty bootycall butt butthole asshole thicc thick phat
cum cums cumming cummed cumshot cumslut jizz jizzed load creampie
fuck fucks fucked fucking fucker fuckers fuckboy fuckboi fuckbuddy fucktoy fuckable
suck sucks sucked sucking sucker blowjob blowjobs bj bjs head deepthroat deepthroated gag gagging
lick licks licked licking eat eating rim rimming rimjob 69
finger fingers fingered fingering fingerbang handjob handjobs jerk jerking jerked wank wanking wanked wanker jack jackoff jerkoff
masturbate masturbating masturbated masturbation fap fapping
ride riding rode grind grinding hump humping humped thrust thrusting pound pounding pounded rail railed railing smash smashed smashing
bang banged banging bone boned boning screw screwed screwing shag shagged shagging
moan moans moaned moaning whimper whimpers whimpered panting gasp gasps gasped
kiss kisses kissed kissing makeout makeouts neck necking hickey hickeys grope groped groping spank spanks spanked spanking
choke choked choking bite bites bit biting
orgasm orgasms orgasmed climax climaxed edging edge edged squirt squirting squirted wet wetter dripping throbbing throb aching
dom domme sub subby brat bratty daddy mommy master mistress kink kinks kinky kinkster fetish fetishes bdsm bondage tied collar collared leash
safeword aftercare degrade degrading degraded praise slutty slut sluts whore whores whorish hoe hoes thot thots skank skanky tramp bimbo
dildo dildos vibrator vibrators buttplug strapon strap-on lube lubed condom condoms toy toys
anal oral doggy doggystyle missionary cowgirl threesome foursome orgy gangbang
pegging pegged facial bukkake
milf milfs dilf dilfs gilf hottie hotties baddie baddies sexpot
onlyfans of nsfw lewd lewds horndog hornball nympho nymphomaniac pervert perv pervy pervs freaky freak
seduce seduced seducing tease teasing teased teaser foreplay quickie hookup hookups hooked fwb dtf ons
breed breeding bred knot knotted
naughty dirty filthy sinful""".split()
words = {}
for line in open(src, encoding="utf-8"):
    m = re.match(r" word=([^,]+),f=(\d+)(.*)", line)
    if m: words[m.group(1)] = (int(m.group(2)), m.group(3).strip())
header = open(src, encoding="utf-8").readline()
def f_of(w, low=95):
    z = zipf_frequency(w, "en")
    return max(low, min(200, int(60 + (z - 1) * 140 / 6))) if z else low
OFF = ",possibly_offensive=true"
for w in SLURS:
    words[w] = (max(words.get(w, (0,))[0], f_of(w)), OFF)
for w in SEXT:
    old = words.get(w)
    # the slang weight stays if it is higher; vulgar ones are flagged, plain ones are not
    plain = w in "sexy sexier sexiest thirsty naked eat eating finger fingers ride riding rode grind grinding thrust thrusting pound pounding pounded bone screw kiss kisses kissed kissing neck necking bite bites bit biting choke choked choking edge edged wet wetter dripping aching gag gagging head load praise tied collar leash toy toys tease teasing teased teaser naughty dirty filthy sinful hookup hookups hooked freak freaky daddy mommy master mistress brat dom sub moan moans moaned moaning gasp gasps gasped panting whimper whimpers whimpered lick licks licked licking suck sucks sucked sucking sucker jack jerk jerked jerking smash smashed smashing bang banged banging rack jugs kitty thick of rail railed railing breed breeding bred knot knotted 69 tramp seduce seduced seducing hickey hickeys spank spanks spanked spanking orgasm orgasms climax climaxed foreplay quickie lube condom condoms vibrator vibrators kink kinks kinky fetish fetishes bondage aftercare safeword degrade degrading degraded hottie hotties baddie baddies sexpot nude nudes nakey makeout makeouts".split()
    # plain words only get an entry if they are new, the main dictionary has them
    if plain and old is None and zipf_frequency(w, "en") >= 3.0: continue
    f = f_of(w)
    words[w] = (max(old[0], f) if old else f, "" if plain else OFF)
with open(out, "w", encoding="utf-8") as o:
    o.write(header)
    for w, (f, rest) in sorted(words.items(), key=lambda x: -x[1][0]):
        o.write(f" word={w},f={f}{(',' + rest.lstrip(',')) if rest else ''}\n")
print(len(words), sum(1 for v in words.values() if 'offensive' in v[1]))
