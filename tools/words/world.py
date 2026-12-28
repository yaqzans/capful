"""Makes core/src/main/resources/world.txt: what dishes, drinks, clothes, medicines, places and products from everywhere are.

Reads the lists that wikidata.py saved (Wikidata, CC0) and Shopify's product taxonomy (MIT). Usage: world.py <data folder> [half]
With "half", every second product is left out, so that the app can be examined on names it was not given.
"""
import re, sys, unicodedata, zlib, os
D = sys.argv[1]; half = len(sys.argv) > 2
def fold(s): return ''.join(c for c in unicodedata.normalize('NFKD', s.replace('ı', 'i').replace('ł', 'l').replace('ø', 'o').replace('đ', 'd').replace('’', "'")) if not unicodedata.combining(c)).lower()
GOOD = re.compile(r"[a-z][a-z' -]{1,30}")
# Names that are also something else that money goes to, or not a thing to buy at all.
NOT = set("""blessed sacrament|communion|manna|eucharist|poison|water|air|gold|silver|blood|people|human|medal|crown|badge|order|solo|sin|pom|fat|man|god|cash|card|bank|rent|salary|loan|money|gift|tip|tax|fee|fine|bill
petrol|gasoline|diesel|taxi|bus|train|love|life|death|house|home|school|church|mosque|temple|charity|donation|friend|mother|father|baby|boy|girl|king|queen|car|bike|phone|paper|book|game|time|day|night|morning|evening
split|half|double|single|change|deposit|transfer|balance|savings|wallet|pocket|purse|account|credit|debit|visa|mobile|nice|most|of|batman|male|altar|sundial|live fish|meat analogue|computer|weapon|gun|buy|bath|reading|mobile|enterprise|orange|victoria|santiago|san jose|union|marry|salt|best|same|bar|york|split|nancy|troy""".replace('\n', '|').split('|'))
world = {}
def put(name, kind):
    name = fold(name).strip()
    if GOOD.fullmatch(name) and name.count(' ') < 4 and name not in NOT and len(name) > (2 if ' ' in name else 3): world.setdefault(name, kind)
def wd(f, kind, least=0):
    if not os.path.exists(f'{D}/wikidata/{f}.tsv'): return print('no', f)
    for l in open(f'{D}/wikidata/{f}.tsv'):
        n, c = l.rstrip('\n').rsplit('\t', 1)
        # An award or an order of knights is worn, but not bought.
        if int(c) >= least and not re.search(r'\b(medal|award|order|honou?rs?|badge|decoration|ribbon bar|culture|cuisine|prize|cross|disease|poisoning)\b', n, re.I): put(re.sub(' as food$', '', n), kind)
for f in ('dish', 'dish2', 'food2', 'food', 'drink', 'eatery'): wd(f, 'F')
for f, least in (('ingredient', 0), ('ingredient2', 0), ('vegetable', 0), ('spice', 0), ('seafood', 0), ('fruit', 5), ('fruit2', 0), ('vegetable2', 0)): wd(f, 'F', least)
wd('clothes', 'S'); wd('cosmetic', 'S'); wd('medicine', 'H'); wd('drug3', 'H', 12)
for f, least in (('jewel', 0), ('furniture', 6), ('toy', 8), ('kitchen', 0), ('tool', 20), ('instrument', 10)): wd(f, 'S', least)
KIND = {'Apparel & Accessories': 'S', 'Electronics': 'S', 'Home & Garden': 'S', 'Hardware': 'S', 'Furniture': 'S', 'Toys & Games': 'S', 'Office Supplies': 'S', 'Luggage & Bags': 'S',
        'Cameras & Optics': 'S', 'Baby & Toddler': 'S', 'Sporting Goods': 'S', 'Arts & Entertainment': 'S', 'Food, Beverages & Tobacco': 'F', 'Vehicles & Parts': 'T', 'Animals & Pet Supplies': 'S'}
for l in open(f'{D}/shopify/categories.txt'):
    if ' : ' not in l or l[0] == '#': continue
    p = [x.strip() for x in l.split(' : ', 1)[1].split(' > ')]
    k = ('H' if 'Health Care' in p else 'S') if p[0] == 'Health & Beauty' else KIND.get(p[0])
    if k == 'F' and re.search('Tobacco|Smok|Vap|Cannabis', ' '.join(p[1:])): k = 'S'
    if k and len(p) > 1 and not (half and zlib.crc32(p[-1].lower().encode()) % 2):
        for n in re.split(r', | & ', p[-1]) if ' ' not in p[-1].replace(' & ', '').replace(', ', '') else [p[-1]]: put(n, k)
for f, least in (('city', 45), ('bigcity', 45), ('sight', 0), ('island', 45), ('country', 0)): wd(f, 'P', least)
with open('core/src/main/resources/world.txt', 'w') as o:
    o.write('# Made by tools/words/world.py from Wikidata (CC0) and the Shopify product taxonomy (MIT). See tools/CREDITS.md.\n')
    for k in 'FSHTP': o.write(k + ' ' + '|'.join(sorted(n for n, x in world.items() if x == k)) + '\n')
print({k: sum(x == k for x in world.values()) for k in 'FSHTP'})
