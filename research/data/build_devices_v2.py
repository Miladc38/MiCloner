#!/usr/bin/env python3
"""v1.4.0 device database: every phone/tablet released 2024 or later for the major brands.

Sources
- Build.MODEL / Build.DEVICE / marketing name: Google Play supported devices CSV
  https://storage.googleapis.com/play_public/supported_devices.csv (downloaded 2026-12-07; same rows as the
  androidtrackers/certified-android-devices mirror, last sync 2026-12-06).
- year + launch Android: series-number rules per brand (curated; each brand's numbering is year-based, e.g.
  Galaxy A5x/A3x/A1x/A0x last digit = model year - 2019, Pixel N = 2015+N). `ys` field says which rule gave it.
  These are NOT read from GSMArena per model (GSMArena answered HTTP 429 to scripted requests); treat as approximate.
- BRAND / MANUFACTURER / PRODUCT templates per brand: brandMeta (evidence = seen | inferred).
Rows without a year (e.g. unknown new series) are dropped rather than guessed.
"""
import csv, json, re, sys, collections

CSV, OLD, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
rows = list(csv.DictReader(open(CSV, encoding='utf-8-sig')))
old = json.load(open(OLD))
by = collections.defaultdict(list)
for r in rows:
    by[(r['Retail Branding'], r['Marketing Name'].replace('\xa0', ' ').strip())].append(r)

def and_for(year, brand=None):
    return {2024: 14, 2025: 15, 2026: 16, 2027: 16}.get(year)

def num(s):
    return int(s)

# Each rule: (picker brand, csv brandings, regex on marketing name, year function(match) -> int|None, model pref regex)
R = []
def rule(brand, csvb, rx, yf, pref=r'.', and_fn=None):
    R.append((brand, csvb, re.compile(rx, re.I), yf, pref, and_fn))

# ---------- Samsung ----------
SAMSUNG_PREF = r'^SM-.*(B|F|B/DS|F/DS|E)$'
def sam_amf(m):
    # model year = 2019 + last digit; A0x/A1x/A2x ship in the autumn/December before their model year.
    s, t, d = m.group(1), int(m.group(2)), int(m.group(3))
    if t not in (0, 1, 2, 3, 5) or d < 5: return None
    if s == 'A' and t in (0, 1, 2): return 2018 + d
    return 2019 + d
rule('Samsung', ['Samsung'], r'^Galaxy ([AMF])(\d)(\d)(s|e)?( 5G)?$', sam_amf, SAMSUNG_PREF)
rule('Samsung', ['Samsung'], r'^Galaxy S(2[4-7])(\+| Ultra| FE| Edge)?( 5G)?$', lambda m: 2000 + int(m.group(1)), SAMSUNG_PREF)
rule('Samsung', ['Samsung'], r'^Galaxy Z (Fold|Flip) ?([6-9])( FE| Special Edition| Ultra)?( 5G)?$', lambda m: 2018 + int(m.group(2)), SAMSUNG_PREF)
rule('Samsung', ['Samsung'], r'^Galaxy Z TriFold$', lambda m: 2025, SAMSUNG_PREF)
rule('Samsung', ['Samsung'], r'^Galaxy Tab S(1[0-2])( FE\+?| Ultra|\+| Lite)?( 5G)?$', lambda m: 2014 + int(m.group(1)), SAMSUNG_PREF)
rule('Samsung', ['Samsung'], r'^Galaxy Tab A(1[1-2])(\+)?( 5G)?$', lambda m: 2014 + int(m.group(1)), SAMSUNG_PREF)
rule('Samsung', ['Samsung'], r'^Galaxy Tab Active ?([5-6])( Pro)?( 5G)?$', lambda m: 2019 + int(m.group(1)), SAMSUNG_PREF)
rule('Samsung', ['Samsung'], r'^Galaxy XCover ?(7|8)( Pro)?$', lambda m: 2017 + int(m.group(1)), SAMSUNG_PREF)

# ---------- Google ----------
PIXEL_AND = {9: 14, 10: 16, 11: 17}
rule('Google', ['Google'], r'^Pixel (9|10|11)(a| Pro| Pro XL| Pro Fold)?$',
     lambda m: 2015 + int(m.group(1)), r'.',
     lambda m, y: 15 if m.group(0) == 'Pixel 9a' else (16 if m.group(0) == 'Pixel 10a' else PIXEL_AND.get(int(m.group(1)))))

# ---------- Xiaomi / Redmi / POCO ----------
XPREF = r'G$|EU$|[A-Z]G$'
def xiaomi_year(m):
    n = m.group(1); suf = (m.group(2) or '').strip()
    base = {'14': 2024, '15': 2025, '15S': 2025, '17': 2025, '18': 2026}.get(n)
    if base and suf.startswith('T'): base = {'14': 2024, '15': 2025, '17': 2026}.get(n)
    return base
rule('Xiaomi', ['Xiaomi'], r'^Xiaomi (14|15S|15|17|18)(T Pro|T| Pro Max| Pro| Ultra| Max| Civi| Fold)?$', xiaomi_year, XPREF)
rule('Xiaomi', ['Xiaomi'], r'^Xiaomi Civi ([4-6])( Pro)?$', lambda m: 2020 + int(m.group(1)), XPREF)
rule('Xiaomi', ['Xiaomi'], r'^Xiaomi MIX (Flip|Fold 4)$', lambda m: 2024, XPREF)
rule('Xiaomi', ['Xiaomi'], r'^Xiaomi MIX Flip 2$', lambda m: 2025, XPREF)
rule('Xiaomi', ['Xiaomi'], r'^Xiaomi Pad (7|8|9)( Pro| Ultra| Pro Max)?$', lambda m: 2017 + int(m.group(1)), r'.')
rule('Xiaomi', ['Xiaomi'], r'^Xiaomi Pad (6S Pro 12.4)$', lambda m: 2024, r'.')
rule('Xiaomi', ['Xiaomi'], r'^Xiaomi Pad (7S Pro 12.5)$', lambda m: 2025, r'.')
def note_year(m):
    return {'13': 2024, '14': 2025, '15': 2026}.get(m.group(1))
rule('Redmi', ['Redmi', 'Xiaomi'], r'^(?:Redmi|REDMI) Note (13|14|15)(R Pro|R|S| SE| Pro\+| Pro| Pro\+ ?5G| Pro 5G| 5G|)( 5G)?$', note_year, r'G$|[A-Z]$')
rule('Redmi', ['Redmi', 'Xiaomi'], r'^(?:Redmi|REDMI) (13|14|15)(C|x|A|R)?( 5G)?$',
     lambda m: {'13': 2024, '14': 2024, '15': 2025}.get(m.group(1)), r'G$|[A-Z]$')
rule('Redmi', ['Redmi', 'Xiaomi'], r'^(?:Redmi|REDMI) A([3-5])( Pro|x| Pro 5G| 5G)?$', lambda m: {3: 2024, 4: 2024, 5: 2025}[int(m.group(1))], r'.')
rule('Redmi', ['Redmi', 'Xiaomi'], r'^(?:Redmi|REDMI) K70 Ultra$', lambda m: 2024, r'.')
rule('Redmi', ['Redmi', 'Xiaomi'], r'^(?:Redmi|REDMI) K(80|90)( Pro| Ultra)?$', lambda m: {'80': 2024, '90': 2025}[m.group(1)], r'.')
rule('Redmi', ['Redmi', 'Xiaomi'], r'^(?:Redmi|REDMI) Turbo ([3-5])( Pro| Max)?$', lambda m: 2021 + int(m.group(1)), r'.')
rule('Redmi', ['Redmi', 'Xiaomi'], r'^(?:Redmi|REDMI) Pad (2|Pro)( 5G)?$', lambda m: 2024, r'.')
rule('POCO', ['POCO', 'Xiaomi'], r'^(?:POCO|Poco) ([FXMC])(\d+)( Pro| Ultra| Plus| Power| Pro Max| Pro\+?|x|s)?( 5G)?$',
     lambda m: {'F': {6: 2024, 7: 2025, 8: 2025, 9: 2026}, 'X': {6: 2024, 7: 2025, 8: 2026}, 'M': {6: 2024, 7: 2025, 8: 2026},
                'C': {61: 2024, 65: 2024, 75: 2024, 71: 2025, 81: 2025, 85: 2025}}[m.group(1).upper()].get(int(m.group(2))),
     r'G$|[A-Z]$')
rule('POCO', ['POCO'], r'^POCO Pad( M1| C1)?$', lambda m: 2024 if not m.group(1) else 2025, r'.')

# ---------- Huawei / Honor ----------
rule('Huawei', ['Huawei'], r'^(?:HUAWEI )?(Mate (6\d|7\d|X6|X7|XT2?)|Pura ([78]\d)|nova (1[2-5]|Flip|Y[67]\d)|MatePad (Pro 1[23]\.\d|1[12](\.\d)? ?S?|SE 1[12]|Air))( (Pro\+?|Ultra|RS|SE|i|s|Pro Max|5G|Plus|Mini))*$',
     lambda m: None, r'.')  # handled by HUAWEI_YEAR below
HUAWEI_YEAR = [(r'Pura 70|nova 12|nova 13|nova Flip|Mate X6|Mate XT\b|Mate 70|MatePad Pro 13\.2|MatePad 11\.5 ?S|MatePad Air', 2024),
               (r'Pura 80|nova 14|Mate 80|Mate X7|Mate XTs|MatePad Pro 12\.2|MatePad 12', 2025),
               (r'nova 15|Pura 90|Mate 90', 2026)]
def honor_year(m):
    t = m.group(0)
    for rx, y in [(r'Magic ?6|200|X[5-9]b|Play ?9|Pad X9', 2024), (r'Magic ?7|300|400|X[5-9]c|Play ?10|Magic V3|Pad X8b', 2024),
                  (r'Magic ?8|500|X[5-9]d|Play ?20|Magic V5|Pad X9a', 2025), (r'X[5-9][ef]|Magic ?9|600', 2026)]:
        if re.search(rx, t, re.I): return y
    return None
rule('Honor', ['Honor'], r'^(?:HONOR|Honor) (Magic ?[6-9]( Pro| Lite| Ultimate| RSR| Pro Air)?|[2-6]00( Pro| Lite| Smart)?|X[5-9][b-f]( Plus| 5G| Pro| Smart| s)?|Play ?(9|10|20)[ACE]?|Magic ?V[3-5]|Pad X(8b|9a|8a|9))$', honor_year, r'.')

# ---------- OPPO / OnePlus / realme ----------
CPH = r'^CPH|^RMX'
rule('Oppo', ['Oppo', 'OPPO'], r'^(?:OPPO )?Find (X[7-9]|N[5-6])( Pro| Ultra| Flip)?$', lambda m: {'X7': 2024, 'X8': 2024, 'X9': 2025, 'N5': 2025, 'N6': 2026}[m.group(1)], CPH)
rule('Oppo', ['Oppo', 'OPPO'], r'^(?:OPPO )?Reno ?(1[1-7])( (Pro|F|FS|A|Pro\+|Pro Max|Pro Mini|c|C))?( 5G)?(/.*)?$', lambda m: {11: 2024, 12: 2024, 13: 2025, 14: 2025, 15: 2025, 16: 2026, 17: 2026}.get(int(m.group(1))), CPH)
rule('Oppo', ['Oppo', 'OPPO'], r'^(?:OPPO )?A(3|5|6)(\d)?( Pro| x| i|x|i|s|k)?( 5G| 4G)?$', lambda m: None, CPH)  # too ambiguous: dropped
rule('Oppo', ['Oppo', 'OPPO'], r'^(?:OPPO )?A([3-6])(x|i|k| Pro)?( 5G)?$', lambda m: 2024, CPH)
rule('Oppo', ['Oppo', 'OPPO'], r'^(?:OPPO )?K1[2-3](x| Plus| Turbo| Pro)?( 5G)?$', lambda m: 2024 if '12' in m.group(0) else 2025, CPH)
rule('Oppo', ['Oppo', 'OPPO'], r'^(?:OPPO )?Pad (3|SE|Neo 2)( Pro| Matte)?$', lambda m: 2024, r'.')
rule('OnePlus', ['OnePlus'], r'^OnePlus (12|13|15|16)(R|s|T| Pro)?( 5G)?$', lambda m: {12: 2024, 13: 2025, 15: 2025, 16: 2026}[int(m.group(1))], CPH)
rule('OnePlus', ['OnePlus'], r'^OnePlus Nord ?(4|5|6|CE ?4|CE ?5|CE ?6|N30 SE|CE4 Lite|CE5|CE6 Lite)( Lite)?( 5G)?$',
     lambda m: 2024 if '4' in m.group(1) or 'N30' in m.group(1) else (2025 if '5' in m.group(1) else 2026), CPH)
rule('OnePlus', ['OnePlus'], r'^OnePlus (Ace (3|3V|5|5 Pro|6|7|7 Pro)|Turbo 6|Pad (2|3|Lite|Go 2|4)|Open|N6x?|N6 Lite)( 5G)?$',
     lambda m: 2024 if re.search(r'Ace 3|Pad 2|Open', m.group(0)) else (2025 if re.search(r'Ace 5|Pad 3|Pad Lite|Go 2|Ace 6', m.group(0)) else 2026), r'.')
rule('Realme', ['realme', 'Realme'], r'^realme (GT ?(6|6T|7|7 Pro|7T|8|8 Pro)|1[2-6]( Pro\+?| Pro| x| \+|x|T|\+)?|C(6[1-7]|7[1-9]|8\d)|P[1-4]( Pro| Speed| Power)?|NARZO (7\d|80|90)( Pro| x| Turbo| Lite)?|Note (5\d|60|70))( 5G| 4G)?$',
     lambda m: None, CPH)
def realme_year(t):
    for rx, y in [(r'GT ?6|\b12\b|\b13\b|C6[1-7]|P1|NARZO 7\d|Note (5\d|60)', 2024), (r'GT ?7|\b14\b|\b15\b|C7\d|P[2-3]|NARZO 80|Note 70', 2025),
                  (r'GT ?8|\b16\b|C8\d|P4|NARZO 90', 2026)]:
        if re.search(rx, t): return y
    return None

# ---------- vivo / iQOO ----------
def vivo_year(t):
    for rx, y in [(r'X100|X Fold3|V30|V40|Y(28|38|58|18|19|29)\b|T3|Y200|Y300\b', 2024), (r'X200|X Fold5|V50|V60|Y(39|29s|19s)|T4|Y400', 2025),
                  (r'X300|V70|Y500|Y600|T5|X Fold6', 2026)]:
        if re.search(rx, t): return y
    return None
rule('Vivo', ['vivo', 'Vivo'], r'^(?:vivo )?(X(100|200|300)( Pro| Ultra| FE| mini| Pro mini|T|s)?|X Fold ?[3-6]( Pro)?|V(30|40|50|60|70)( Pro| Lite| e|e| SE)?|T(3|4|5)( Pro| Ultra| Lite|x|R)?|Y(18|19|28|29|38|39|58|200|300|400|500|600)(e|s|t|i| Pro| GT| Plus)?)( 5G| 4G)?$',
     lambda m: vivo_year(m.group(0)), r'^V\d{4}$')
rule('iQOO', ['iQOO', 'vivo', 'Vivo'], r'^(?:iQOO|IQOO) ((1[2-6])( Pro| Ultra|R|T)?|Neo ?(9|10|11|12)( Pro\+?| SE| Racing)?|Z(9|10|11|12)( Pro| Lite| Turbo\+?| Turbo|x|s|i|R|S)?( Lite)?( 44W)?|Pad ?5( Pro)?|Pad Ultra)( 5G)?$',
     lambda m: None, r'^I\d{4}$|^V\d{4}$')
def iqoo_year(t):
    for rx, y in [(r'iQOO (12|13)\b|Neo ?(9|10)\b|Z9', 2024), (r'iQOO 15\b|iQOO (15R|15T)|Neo ?10 Pro|Neo ?11|Z10|Pad ?5', 2025),
                  (r'iQOO 16|Neo ?12|Z1[12]|15 Ultra|Pad Ultra', 2026)]:
        if re.search(rx, t): return y
    return None

# ---------- Motorola ----------
def moto_year(t):
    m = re.search(r'\b(20\d\d)\b', t)
    if m: return int(m.group(1)) if int(m.group(1)) >= 2024 else None
    for rx, y in [(r'edge 50|razr 50|g(04|24|34|45|54|64|74|84|85)\b|g04s|g24 power', 2024), (r'edge 60|razr 60|g(05|15|35|55|56|75|86|96)\b|g06', 2025),
                  (r'edge 70|razr 70|signature|razr fold|g(17|57|67|77|87|100)\b', 2026)]:
        if re.search(rx, t): return y
    return None
rule('Motorola', ['Motorola'], r'^(motorola (edge (50|60|70)( pro\+?| ultra| fusion ?\+?| neo| stylus| plus| max|s pro| pro)?|edge 202[4-6]|razr (50|60|70)( ultra| plus|s|d.*)?|razr( plus| ultra)? 202[4-6]|razr fold( 2026)?|signature( 27)?)|moto g(04s?|05|06|15|17|24|34|35|45|54|55|56|57|64|67|75|77|84|85|86|87|96|100)( power| 5G| play)*( - 202[4-6])?|moto g (play|power|stylus)( 5G)? - 202[4-6]|moto g 5G - 202[4-6])$',
     lambda m: moto_year(m.group(0)), r'.')

# ---------- Nothing ----------
rule('Nothing', ['Nothing'], r'^(?:Nothing )?Phone \((2a|2a\) Plus|3|3a|3a\) Pro|3a\) Lite|4a|4a\) Pro|4b|4)\)?( Plus| Pro| Lite)?$',
     lambda m: {'2a': 2024, '2a) Plus': 2024, '3': 2025, '3a': 2025, '3a) Pro': 2025, '3a) Lite': 2025, '4a': 2026, '4a) Pro': 2026, '4b': 2026, '4': 2026}.get(m.group(1)), r'.')
rule('Nothing', ['Nothing', 'CMF'], r'^CMF Phone ([12])( Pro)?$', lambda m: 2023 + int(m.group(1)), r'.')

# ---------- Transsion: Tecno / Infinix / itel ----------
def tecno_year(t):
    for rx, y in [(r'CAMON 30|SPARK 20|SPARK 30|POVA 6|PHANTOM V2|POP 9|SPARK Go 2024|POVA 6', 2024), (r'CAMON 40|SPARK 40|POVA 7|PHANTOM V3|POP 10|SPARK Go 2025|SPARK Go 2\b|SPARK Slim', 2025),
                  (r'CAMON 50|SPARK 50|POVA 8|POP 20|SPARK Go 3|PHANTOM V4', 2026)]:
        if re.search(rx, t, re.I): return y
    return None
rule('Tecno', ['Tecno', 'Tecno Mobile'], r'^(?:TECNO )?(CAMON (30|40|50)|SPARK (20|30|40|50)|SPARK Go (2024|2025|2|3)|SPARK Slim|POVA ?(6|7|8)|PHANTOM V ?(Fold|Flip) ?[2-4]|POP (9|10|20))( (Pro|Premier|S|C|5G|Pro\+?|Neo|Curve|Ultra|T|Plus|Air))*( 5G)?$',
     lambda m: tecno_year(m.group(0)), r'.')
def infinix_year(t):
    for rx, y in [(r'NOTE 40|HOT 40|HOT 50|SMART 8|SMART 9|ZERO 40|GT 20|ZERO Flip', 2024), (r'NOTE 50|HOT 60|SMART 10|ZERO 50|GT 30', 2025), (r'NOTE 60|HOT 70|SMART 20|GT 40|ZERO 60', 2026)]:
        if re.search(rx, t, re.I): return y
    return None
rule('Infinix', ['Infinix'], r'^(?:Infinix )?(NOTE (40|50|60)|HOT (40|50|60|70)|SMART (8|9|10|20)|ZERO (40|50|60|Flip)|GT (20|30|40))( (Pro\+?|i|s|X|5G|Plus|HD|Pro|e|Ultra|PLUS))*( 5G)?$',
     lambda m: infinix_year(m.group(0)), r'.')
def itel_year(t):
    for rx, y in [(r'S24|A70|P55|A50|P65', 2024), (r'S25|A80|A90|P70|A100|Super 26|POWER 70', 2025), (r'S26|A95|P80|POWER 80|A200', 2026)]:
        if re.search(rx, t, re.I): return y
    return None
rule('itel', ['Itel'], r'^itel (S2[4-6]( Ultra)?|A(50|70|80|90|95|100|200)C?|P(55|65|70|80)( 5G|\+|T|C)?|Super 26 Ultra|POWER (70|80)( 5G)?)$', lambda m: itel_year(m.group(0)), r'.')

# ---------- Sony / Asus / Nokia+HMD / ZTE / nubia ----------
rule('Sony', ['Sony'], r'^Xperia (1|5|10) (VI|VII|VIII)$', lambda m: {'VI': 2024, 'VII': 2025, 'VIII': 2026}[m.group(2)], r'^XQ-.*(54|44)$|^XQ-')
rule('Asus', ['Asus'], r'^(ROG Phone (8|9|10)( series| Pro| FE)?|Zenfone (11|12|13) Ultra)$',
     lambda m: 2024 if re.search(r'Phone 8|Zenfone 11', m.group(0)) else (2025 if re.search(r'Phone 9|Zenfone 12', m.group(0)) else 2026), r'.')
rule('Nokia', ['Nokia'], r'^Nokia (G42 5G|C32|G310 5G|C210|C300|G400 5G|X30 5G|XR21)$', lambda m: None, r'.')  # 2022-23: dropped
rule('HMD', ['HMD'], r'^HMD (Skyline|Pulse(\+| Pro)?|Fusion( X1)?|Aura|Arc|ARC|Crest( Max)?|CREST( MAX)?|Vibe ?2?( Pro)?( 5G)?|Key|KEY|Pearl|Fuse|G55|XR21|T21|Barça Fusion)$',
     lambda m: 2025 if re.search(r'Vibe ?2|Pearl|Fuse|G55|Fusion X1|Key|KEY|Barça', m.group(0)) else 2024, r'.')
def zte_year(t):
    for rx, y in [(r'Blade A35|Blade A55|Blade A75|Blade V60|Axon 60|nubia Focus|nubia Flip ?2?\b|nubia Music|nubia Neo 2', 2024),
                  (r'Blade A36|Blade A56|Blade A76|Blade V70|nubia Neo 3|nubia Air|nubia Focus 2|nubia V70', 2025), (r'Blade A37|Blade V80|nubia Neo 4|nubia Fold', 2026)]:
        if re.search(rx, t, re.I): return y
    return None
rule('ZTE', ['ZTE'], r'^(ZTE )?(Blade (A35|A55|A75|A36|A56|A76|A37|V60|V70|V80)( Lite| Pro| Plus| Vita| Design| core| Core| e| 5G)*|Axon 60( Ultra| Lite)?)( 5G)?$', lambda m: zte_year(m.group(0)), r'.')
rule('nubia', ['ZTE', 'Nubia'], r'^(nubia (Focus( 2)?( Pro)?( 5G)?|Flip ?2?( 5G)?|Music|Neo ?[2-4]( 5G)?|Air|V70( Design| Max)?|Fold)|REDMAGIC (9|10|11)S?( Pro\+?| Air| Pro)?)$',
     lambda m: zte_year(m.group(0)) or (2024 if 'MAGIC 9' in m.group(0) or 'MAGIC 10 Air' in m.group(0) else (2025 if 'MAGIC 10' in m.group(0) else 2026) if 'MAGIC' in m.group(0) else None), r'.')
rule('nubia', ['REDMAGIC'], r'^REDMAGIC (9|10|11)S?( Pro\+?| Air| Pro)?$', lambda m: {9: 2024, 10: 2025, 11: 2026}[int(m.group(1))], r'.')

# brands needing a function on the full string (regex group None above)
TEXT_YEAR = {'Realme': realme_year, 'iQOO': iqoo_year}
def huawei_year(t):
    for rx, y in HUAWEI_YEAR:
        if re.search(rx, t): return y
    return None
TEXT_YEAR['Huawei'] = huawei_year

META_NEW = {
 'Redmi':   dict(manufacturer='Xiaomi', brand='Redmi', product='{device}_global', incremental='OS2.0.{n2}.0.V{L4}MIXM', imeiRbi=['86'], evidence='seen (Redmi/dandelion_global2/dandelion); _global suffix inferred'),
 'POCO':    dict(manufacturer='Xiaomi', brand='POCO', product='{device}_global', incremental='OS2.0.{n2}.0.V{L4}MIXM', imeiRbi=['86'], evidence='inferred (same build system as Xiaomi)'),
 'iQOO':    dict(manufacturer='vivo', brand='iQOO', product='{device}', incremental='compiler{d6}', imeiRbi=['86'], evidence='inferred'),
 'Nothing': dict(manufacturer='Nothing', brand='Nothing', product='{device}', incremental='{d6}', imeiRbi=['35'], evidence='inferred'),
 'Tecno':   dict(manufacturer='TECNO', brand='TECNO', product='{model}-OP', incremental='{d6}', imeiRbi=['35'], evidence='inferred'),
 'Infinix': dict(manufacturer='INFINIX', brand='Infinix', product='{model}-OP', incremental='{d6}', imeiRbi=['35'], evidence='inferred'),
 'itel':    dict(manufacturer='ITEL', brand='Itel', product='{model}-OP', incremental='{d6}', imeiRbi=['35'], evidence='inferred'),
 'HMD':     dict(manufacturer='HMD Global', brand='HMD', product='{device}_00WW', incremental='00WW_{n1}_{n3}', imeiRbi=['35'], evidence='inferred'),
 'ZTE':     dict(manufacturer='ZTE', brand='ZTE', product='{model}', incremental='{d6}', imeiRbi=['86'], evidence='inferred'),
 'nubia':   dict(manufacturer='nubia', brand='nubia', product='{model}', incremental='{d6}', imeiRbi=['86'], evidence='inferred'),
}
META = dict(old['brandMeta']); META.update(META_NEW)

ORDER = ['Samsung', 'Xiaomi', 'Redmi', 'POCO', 'Google', 'Huawei', 'Honor', 'Oppo', 'OnePlus', 'Realme', 'Vivo', 'iQOO',
         'Motorola', 'Nothing', 'Tecno', 'Infinix', 'itel', 'Sony', 'Asus', 'Nokia', 'HMD', 'ZTE', 'nubia']
BRAND_FOR = {'Redmi': 'Redmi', 'POCO': 'POCO'}

out_models = collections.OrderedDict((b, {}) for b in ORDER)
seen_names = collections.defaultdict(set)
for (retail, name), rs in by.items():
    if not name or re.search(r'[\u4e00-\u9fff]', name): continue  # China-only names skipped (Chinese marketing names)
    for brand, csvb, rx, yf, pref, and_fn in R:
        if retail not in csvb: continue
        m = rx.match(name)
        if not m: continue
        year = yf(m)
        ys = 'series-rule'
        if year is None and brand in TEXT_YEAR: year = TEXT_YEAR[brand](name)
        if year is None: continue
        year = min(year, 2026)  # nothing in a Dec-2026 list has shipped in 2027 yet
        if year < 2024 and not (brand == 'Samsung' and re.match(r'^Galaxy A[0-2]5', name)): continue
        andv = and_fn(m, year) if and_fn else and_for(year)
        key = name.lower().replace(' ', '')
        if key in seen_names[brand]:
            ex = out_models[brand][key]; ex['_rows'].extend(rs); break
        seen_names[brand].add(key)
        out_models[brand][key] = dict(marketingName=name, _rows=list(rs), _pref=pref, year=year, android=andv, ys=ys)
        break

# Huawei phones since 2019 are not Play-certified, so they are missing from the CSV. Source instead:
# github.com/KHwang9883/MobileModels brands/huawei_global_en.md (model codes). Build.DEVICE = "HW" + model prefix (the
# pattern every certified Huawei row in the CSV follows, e.g. VOG-L09 -> HWVOG); marked inferred.
cur = None
for line in open('mm_huawei_global_en.md', encoding='utf-8'):
    mh = re.match(r'^\*\*(.+?) \(`[^`]+`\):\*\*', line)
    if mh: cur = mh.group(1).strip(); continue
    if cur and line.startswith('`'):
        codes = re.findall(r'`([A-Z0-9]{3}-[A-Z0-9]+)`', line)
        y = huawei_year(cur)
        if not codes or not y: cur = None; continue
        key = cur.lower().replace(' ', '')
        if key not in out_models['Huawei']:
            out_models['Huawei'][key] = dict(marketingName=cur, _rows=[{'Model': c, 'Device': 'HW' + c[:3]} for c in codes], _pref=r'.', year=y,
                                             android=None, ys='MobileModels')
        cur = None

ALLNEW = {k for b in ORDER for k in out_models[b]}
final = collections.OrderedDict()
for b in ORDER:
    lst = []
    for k, e in out_models[b].items():
        rs = e.pop('_rows'); pref = e.pop('_pref')
        pick = [r for r in rs if re.search(pref, r['Model'])] or rs
        pick.sort(key=lambda r: (len(r['Model']), r['Model']))
        p = pick[0]
        # stability: a model already in the 1.3 list keeps its primary MODEL/DEVICE (existing picks + reference tests)
        for o in old['brands'].get(b, []):
            if o['marketingName'].lower().replace(' ', '') == k: p = {'Model': o['model'], 'Device': o['device']}
        meta = META[b]
        lst.append(dict(marketingName=e['marketingName'], model=p['Model'], device=p['Device'],
                        buildBrand=BRAND_FOR.get(b, meta['brand']), manufacturer=meta['manufacturer'],
                        year=e['year'], android=e['android'], **({'os': 'HarmonyOS'} if b == 'Huawei' else {}),
                        variants=[{'model': a, 'device': d} for a, d in sorted({(r['Model'], r['Device']) for r in rs})][:16]))
    names = {x['marketingName'].lower().replace(' ', '') for x in lst}
    for o in old['brands'].get(b, []):
        if o['marketingName'].lower().replace(' ', '') in names or o['marketingName'].lower().replace(' ', '') in ALLNEW: continue
        o2 = dict(o); o2['manufacturer'] = META[b]['manufacturer']; o2['year'] = None; o2['android'] = None; o2['legacy'] = True
        lst.append(o2)
    # newest first; within a year keep a natural order by marketing name (descending number = newer/higher tier first)
    def nk(x):
        nums = [int(n) for n in re.findall(r'\d+', x['marketingName'])] or [0]
        return (-(x['year'] or 0), -max(nums), x['marketingName'])
    lst.sort(key=nk)
    final[b] = lst

out = {'version': 2, 'generated': '2026-12-07',
       'source': {'models': 'Google Play supported devices CSV https://storage.googleapis.com/play_public/supported_devices.csv (downloaded 2026-12-07); mirror: github.com/androidtrackers/certified-android-devices (sync 2026-12-06)',
                  'columns': 'marketingName = CSV "Marketing Name", device (Build.DEVICE) = CSV "Device", model (Build.MODEL) = CSV "Model"',
                  'year': 'release year from each brand\'s year-based series numbering (curated rules in work/devdb/build_devices_v2.py; approximate, not per-model verified)',
                  'android': 'Android version at launch estimated from year (2024=14, 2025=15, 2026=16; Pixel per model)'},
       'fingerprintFormat': old['fingerprintFormat'], 'fingerprintNote': old['fingerprintNote'],
       'brandMeta': {b: META[b] for b in ORDER}, 'brands': final}
json.dump(out, open(OUT, 'w'), ensure_ascii=False, separators=(',', ':'))
tot = 0
for b, l in final.items():
    tot += len(l); yrs = collections.Counter(x['year'] or 0 for x in l)
    print(f"{b:9s} {len(l):4d} {dict(sorted(yrs.items()))}  e.g. {', '.join(x['marketingName'] for x in l[:3])}")
print('TOTAL', tot)
