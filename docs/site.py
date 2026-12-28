#!/usr/bin/env python3
"""Puts the app's own palettes into index.html, so that the website and the app never drift apart. ColoursTest writes them. Run from docs/."""
import json, re
s = open('index.html').read(); out = json.load(open('../app/build/palettes.json'))
s = re.sub(r'/\*palettes\*/.*?/\*end\*/', lambda _: '/*palettes*/' + json.dumps(out, separators=(',', ':')) + '/*end*/', s, flags=re.S)
open('index.html', 'w').write(s); print(len(out), 'palettes')
