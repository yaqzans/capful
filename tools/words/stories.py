"""Joins sentences whose right answer is known into stories, so that whole days can be tested by the thousand.

Usage: stories.py <seed> <how many> <out file> [folder with the lists of sentences that are wrong on their own]
Every sentence comes from the exams in core/src/test/resources. One that is not understood alone is left out, so whatever
goes wrong in a story is about telling several things at once.
"""
import random, re, sys, os, glob
seed, count, out = int(sys.argv[1]), int(sys.argv[2]), sys.argv[3]; bad = sys.argv[4] if len(sys.argv) > 4 else None
R = random.Random(seed); HERE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../core/src/test/resources/')
wrong = set()
for f in glob.glob(bad + '/phrases*.txt') if bad else []:
    t = open(f).read().split('\n')[1:]; wrong |= {t[i].strip() for i in range(0, len(t), 3)}
S = []
for f in sorted(glob.glob(HERE + 'phrases*.txt')):
    for l in open(f):
        if '=>' not in l or l.startswith('#'): continue
        said, want = [x.strip() for x in l.split('=>')]
        # One clear thing: no question, no other day, no balance, nothing that is a whole story already.
        if said in wrong or not all(re.match(r'[EILRTBPD] [0-9.]+ ', w) for w in want.split(' + ')) or '@' in want or re.search(r'[.!?;:] |\n', said) or want.count('+') > 1: continue
        if not 2 <= len(said.split()) <= 16 or re.search(r'\b(yesterday|today|tomorrow|last|on (mon|tue|wed|thu|fri|sat|sun)|(mon|tues|wednes|thurs|fri|satur|sun)day|again|all of it|both|the rest|ago|\d(st|nd|rd|th))\b', said, re.I): continue
        # Names are compared in small letters, and the app has no kind of its own for fees, school or family.
        want = ' + '.join(re.sub(r'^(\S+ \S+ \S+) (fees|education|family|gifts?|business|pets?|beauty|home|personal|housing|work|income) ', r'\1 ~ ', w) for w in want.lower().split(' + ')); want = re.sub(r'(^|\+ )([a-z]) ', lambda m: m.group(1) + m.group(2).upper() + ' ', want)
        # Nobody said where it came from: then any place is a fair guess, because the neighbours in a story may say it.
        if not re.search(r'\b(cash|pocket|wallet|purse|notes?|coins?|hand|bill|change)\b', said, re.I): want = re.sub(r'(^|\+ )(\w \S+) cash ', r'\1\2 ~ ', want)
        S.append((said.rstrip('.! '), want))
S = sorted(set(S)); print(len(S), 'sentences')
low = lambda s: s if re.match(r"I\b|I'|[A-Z]{2}|[A-Z]\w+ (paid|gave|sent|owes|returned|lent)", s) else s[0].lower() + s[1:]
cap = lambda s: s[0].upper() + s[1:]
JOIN = [('. ', cap, 5), (', then ', low, 3), ('. then ', low, 1), (', and ', low, 2), ('. Also ', low, 1), ('. After that ', low, 1), ('\n', cap, 1), ('; ', low, 1), (' and then ', low, 1), ('. Later ', low, 1), ('... ', low, 1)]
OPEN = ['', '', '', 'ok so today ', 'long day. ', 'Today: ', 'so ', 'my day: ', 'Busy one. ', 'hey, ']
def story():
    n = R.choice((2, 3, 3, 4, 4, 5)); parts = R.sample(S, n); text = R.choice(OPEN); text += low(parts[0][0]) if text and text[-2] not in '.' else cap(parts[0][0]); want = [parts[0][1]]
    for said, w in parts[1:]:
        j, f, _ = R.choices(JOIN, [x[2] for x in JOIN])[0]; text += j + f(said); want.append(w)
    return text + R.choice(('.', '', '.')), ' + '.join(want)
with open(out, 'w') as o:
    for _ in range(count): a, b = story(); o.write(a.replace('\n', ' \u2028 ') + ' => ' + b + '\n')
