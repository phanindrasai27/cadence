#!/usr/bin/env python3
"""Build library/library.json: Free Exercise DB records + MoveKit MET/pattern join + art assignment.

    python3 library/tools/build_library.py --out library

Sources (all fetched by tools/fetch_sources.py, see INTEGRATION.md):
  free-exercise-db  dist/exercises.json   Unlicense
  movekit           data/exercises.json   CC BY 4.0   (MET, movement pattern, difficulty)
  everkinetic       exercises.json        CC BY-SA 4.0 (start/end drawings)
"""

CARDIO_MODE = {
    'aqua-jogging': 'Steady',
    'assault-runner': 'RunWalk',
    'bicycling': 'LongIntervals',
    'bicycling-stationary': 'LongIntervals',
    'burpees': 'Hiit',
    'butt-kicks': 'Hiit',
    'elliptical-trainer': 'LongIntervals',
    'fan-bike': 'LongIntervals',
    'high-knees': 'Hiit',
    'hiking': 'Steady',
    'hill-sprints': 'ShortIntervals',
    'jogging-treadmill': 'RunWalk',
    'jumping-jacks': 'Hiit',
    'kickboard-swimming': 'Sets',
    'prowler-sprint': 'ShortIntervals',
    'recumbent-bike': 'LongIntervals',
    'rope-jumping': 'Hiit',
    'rowing-on-water': 'ShortIntervals',
    'rowing-stationary': 'ShortIntervals',
    'rucking': 'Steady',
    'running-outdoor': 'RunWalk',
    'running-treadmill': 'RunWalk',
    'shadow-boxing': 'Hiit',
    'shuttle-runs': 'ShortIntervals',
    'skating': 'Steady',
    'sprints': 'ShortIntervals',
    'stairmaster': 'LongIntervals',
    'step-mill': 'LongIntervals',
    'swimming-backstroke': 'Sets',
    'swimming-breaststroke': 'Sets',
    'swimming-butterfly': 'Sets',
    'swimming-freestyle': 'Sets',
    'trail-running-walking': 'RunWalk',
    'walking-outdoor': 'Steady',
    'walking-treadmill': 'Steady',
}

import argparse, json, os, re, difflib, hashlib

# ---------- vocabulary ----------
MUSCLE = {
 'abdominals':'Core','lats':'Back','middle back':'Back','traps':'Trapezius','abductors':'Glutes',
 'adductors':'Adductors','neck':'Neck','lower back':'Lower Back','chest':'Chest','shoulders':'Shoulders',
 'biceps':'Biceps','triceps':'Triceps','forearms':'Forearms','quadriceps':'Quadriceps',
 'hamstrings':'Hamstrings','glutes':'Glutes','calves':'Calves'}
EQUIP = {'body only':'Bodyweight','barbell':'Barbell','dumbbell':'Dumbbell','kettlebells':'Kettlebell',
 'cable':'Cable','machine':'Machine','bands':'Band','medicine ball':'Medicine Ball',
 'exercise ball':'Exercise Ball','foam roll':'Foam Roll','e-z curl bar':'EZ Bar','other':'Other'}
LEVEL = {'beginner':'beginner','intermediate':'intermediate','expert':'advanced'}
PATTERNS = ['Push','Pull','Squat','Hinge','Lunge','Core','Isolation','Cardio','Mobility','Stretch',
            'Plyometric','Rotation','Hip Abduction','Carry']

# ---------- name matching ----------
STOP=set("""with the a an of on to and using body weight bodyweight dumbbells dumbbell barbells barbell cables cable
machine smith band bands ez bar e z curl bar version variations variation style position""".split())
def norm(s):
    s=s.lower().replace('&',' and ').replace('/',' ')
    s=re.sub(r'\([^)]*\)',' ',s); s=re.sub(r"[^a-z0-9 ]+"," ",s)
    return " ".join(t for t in s.split() if t not in STOP)
def key(s): return " ".join(sorted(norm(s).split()))
def slug(s):
    s=s.lower().replace('+',' plus ')
    s=re.sub(r"[^a-z0-9]+","-",s).strip('-')
    return re.sub(r'-+','-',s)

# ---------- art matching (everkinetic -> free exercise db) ----------
EK_MUS={'gluts':'glutes','glute':'glutes','deltoid':'shoulders','delts':'shoulders','obliques':'abdominals',
 'lower abdominals':'abdominals','abdominal':'abdominals','hamstring':'hamstrings','quads':'quadriceps',
 'quad':'quadriceps','trap':'traps','trapezius':'traps','lat':'lats','forearm':'forearms','calv':'calves',
 'bicep':'biceps','tricep':'triceps','pecs':'chest','pectorals':'chest','upper back':'middle back',
 'back':'middle back','neck extensors':'neck','neck flexors':'neck','hip flexors':'abdominals','gluteus':'glutes'}
def ek_muscles(e):
    out=set()
    for part in re.split(r'[,/]', (e.get('primary') or '').lower()):
        part=part.strip()
        for k,v in EK_MUS.items():
            if part.startswith(k): out.add(v); break
    for part in (e.get('secondary') or []):
        part=str(part).lower().strip()
        for k,v in EK_MUS.items():
            if part.startswith(k): out.add(v); break
    return out
def eqwords(s):
    t=set(re.findall(r"[a-z0-9]+", s.lower())); w=set()
    for word,tag in (('barbell','barbell'),('barbells','barbell'),('dumbbell','dumbbell'),
                     ('dumbbells','dumbbell'),('cable','cable'),('band','band'),('bands','band'),
                     ('machine','machine'),('smith','smith'),('kettlebell','kettlebell'),
                     ('kettlebells','kettlebell'),('ball','ball')):
        if word in t: w.add(tag)
    return w

def has_frames(ek_root, num):
    return all(os.path.exists(os.path.join(ek_root,'dist','png',f'{num}-{p}.png')) for p in ('relaxation','tension'))

def art_map(fedb, ek, ek_root):
    fidx={}
    for f in fedb: fidx.setdefault(key(f['name']),[]).append(f)
    cands=[]
    for e in ek:
        if not has_frames(ek_root, e['id_num']): continue
        k=key(e['title']); pool=[]
        if k in fidx: pool=[(f,1.0,'exact') for f in fidx[k]]
        else:
            for ck in difflib.get_close_matches(k,list(fidx),n=3,cutoff=0.84):
                r=difflib.SequenceMatcher(None,k,ck).ratio()
                pool+=[(f,round(r,3),'fuzzy') for f in fidx[ck]]
        em=ek_muscles(e)
        for f,r,kind in pool:
            if not (em & (set(f['primaryMuscles'])|set(f['secondaryMuscles']))): kind+='-muscle'
            a,b=eqwords(e['title']),eqwords(f['name'])
            if a and b and not (a&b): kind+='-eq'
            cands.append((f['id'],e,r,kind))
    def rank(c):
        fid,e,r,kind=c
        return -(r+(1 if 'exact' in kind else 0)-(0.6 if 'muscle' in kind else 0)-(0.6 if 'eq' in kind else 0))
    best={}
    for c in sorted(cands,key=rank): best.setdefault(c[0],c)
    names={f['id']:f['name'] for f in fedb}
    cats={f['id']:f['category'] for f in fedb}
    out={}
    for fid,(fid2,e,r,kind) in best.items():
        if 'muscle' in kind or 'eq' in kind: continue
        # `kind` here is about the movement, not about the strings: the ranking above used the
        # name match, and this is the question the screen has to answer.
        out[fid]={'num':e['id_num'],'title':e['title'],
                  'kind':'exact' if same_movement(names[fid],e['title'],cats[fid]) else 'similar'}
    # One drawing, one claim. The test above asks about one record at a time, so a plate whose
    # title names no kit ("Bench Press") passes for every variant that uses it and four records
    # each say "a drawing of this movement" over a drawing that can only be one of them. When the
    # records using a plate disagree about kit or posture, at most one of them can be exact: the
    # one whose own kit and posture are exactly what the plate's title states. If that is none of
    # them, or more than one, the plate is nobody's.
    by_num={}
    for fid,e in out.items(): by_num.setdefault(e['num'],[]).append(fid)
    for num,fids in by_num.items():
        if len(fids)<2: continue
        # Category is part of the signature because the words are not enough: "Iron Cross with
        # Dumbbells" and "Iron Crosses (stretch)" reduce to the same words once the parenthetical
        # goes, and a stretch and a lift are not the same movement however they are spelled.
        sig={fid:(frozenset(classify_words(names[fid])[1]),frozenset(classify_words(names[fid])[2]),
                  cats[fid]) for fid in fids}
        if len(set(sig.values()))==1: continue
        _,plate_kit,plate_pos=classify_words(out[fids[0]]['title'])
        plate=(frozenset(plate_kit),frozenset(plate_pos))
        keep=[fid for fid in fids
              if (sig[fid][0],sig[fid][1])==plate and out[fid]['kind']=='exact']
        if len(keep)==1:
            for fid in fids:
                if fid!=keep[0]: out[fid]['kind']='similar'
        else:
            for fid in fids: out[fid]['kind']='similar'
    return out

# ---------- is the drawing this movement? ----------
# The name match above says whether a plate's title equals a record's name. That is not the
# question a reader asks in front of the picture: "Push Ups" is the same movement as "Pushups",
# and "Decline Chest Press" is not the same movement as "Incline Cable Chest Press". This decides
# the second question, from the two names, with the rules the dataset's own spelling needs.
CLASSIFY_STOP=set("""with the a an of on to and using body weight bodyweight dumbbells dumbbell barbells
barbell cables cable machine smith band bands ez bar version variations variation style position""".split())
CLASSIFY_KIT={'barbell':'barbell','barbells':'barbell','dumbbell':'dumbbell','dumbbells':'dumbbell',
 'db':'dumbbell','cable':'cable','cables':'cable','pulley':'cable','machine':'machine','band':'band',
 'bands':'band','kettlebell':'kettlebell','kettlebells':'kettlebell','smith':'smith','ez':'ez',
 'ball':'ball','bodyweight':'bodyweight','rope':'rope','plate':'plate','sled':'sled'}
CLASSIFY_MUSCLE={'ab','abs','abdominal','bicep','biceps','tricep','triceps','delt','delts','deltoid',
 'pec','pecs','chest','lat','lats','glute','glutes','hamstring','hamstrings','quad','quads','calf',
 'calves','trap','traps','forearm','forearms','adductor','adductors','core','shoulder','shoulders',
 'neck','back'}
CLASSIFY_SYN={'single':'one'}
# Posture, which the plates state as often as they leave it out. A posture one name states and the
# other does not is not a disagreement; two postures that share nothing are ("standing" against
# "seated" is a different position on the same movement).
CLASSIFY_POS={'seated':'seated','standing':'standing','lying':'lying','prone':'prone',
              'supine':'supine','kneeling':'kneeling','kneel':'kneeling','half':'half'}
CLASSIFY_COMPOUND={('push','up'):'pushup',('pull','up'):'pullup',('chin','up'):'chinup',
                   ('sit','up'):'situp',('step','up'):'stepup',('dead','lift'):'deadlift'}

def raw(name):
    """The name as written, lowercased, with nothing dropped: what a reader sees on the two
    sides, before any of the folding above."""
    return re.sub(r"[^a-z0-9]+","",name.lower())

def classify_words(name):
    """The words that say which movement a name is about, and the kit it names."""
    # A parenthetical in this dataset is an alternative name ("Hyperextensions (Back Extensions)",
    # "(Clean Grip)"), not a different movement, so it does not change the answer.
    ws=re.sub(r"\([^)]*\)"," ",name.lower())
    ws=re.sub(r"[^a-z0-9 ]+"," ",ws).split()
    kit={CLASSIFY_KIT[w] for w in ws if w in CLASSIFY_KIT}
    pos={CLASSIFY_POS[w] for w in ws if w in CLASSIFY_POS}
    out=[]
    for w in ws:
        if w in CLASSIFY_STOP or w in CLASSIFY_KIT or w in CLASSIFY_MUSCLE: continue
        if w in CLASSIFY_POS: continue
        w=CLASSIFY_SYN.get(w,w)
        if len(w)>=3 and w.endswith('s') and not w.endswith('ss'): w=w[:-1]
        if len(w)>4 and w.endswith('ing'): w=w[:-3]
        if len(w)>3 and w.endswith('e'): w=w[:-1]
        out.append(w)
    merged=[]; i=0
    while i<len(out):
        pair=tuple(out[i:i+2])
        if pair==('bent','over'): merged.append('bentover'); i+=2
        elif pair in CLASSIFY_COMPOUND: merged.append(CLASSIFY_COMPOUND[pair]); i+=2
        else: merged.append(out[i]); i+=1
    return sorted(merged), kit, pos

def one_edit(x,y):
    if x==y: return False
    if len(x)==len(y):
        d=[i for i in range(len(x)) if x[i]!=y[i]]
        if len(d)==1: return True
        if len(d)==2 and d[1]==d[0]+1 and x[d[0]]==y[d[1]] and x[d[1]]==y[d[0]]: return True
        return False
    if abs(len(x)-len(y))==1:
        s,t=(x,y) if len(x)<len(y) else (y,x)
        for i in range(len(t)):
            if t[:i]+t[i+1:]==s: return True
    return False

def spelling_of_one_word(a,b):
    """One word of a name is misspelt the other way. Short words are not guessed at: 'sit' and
    'side' are one letter apart and two different movements."""
    if len(a)!=len(b) or not a: return False
    diff=[i for i in range(len(a)) if a[i]!=b[i]]
    if len(diff)!=1: return False
    x,y=a[diff[0]],b[diff[0]]
    if not one_edit(x,y): return False
    if len(x)==len(y) and len(x)>=5: return True          # one letter substituted
    if len(x)==len(y) and len(x)>=3 and sorted(x)==sorted(y): return True   # two letters swapped
    if abs(len(x)-len(y))==1 and min(len(x),len(y))>=5: return True         # one letter missing
    return False

def same_movement(record_name, plate_title, record_category=''):
    """Would a reader looking at the drawing think it is this movement?

    Kit that both names state and that disagrees is not the same movement (a dumbbell fly is not a
    bodyweight fly); kit that only one name states is not a disagreement, because plates often
    leave it out. Everything else is compared on the words that name the movement, with the
    dataset's plural, spacing, compound and spelling variants folded together."""
    wa,ka,pa=classify_words(record_name)
    wb,kb,pb=classify_words(plate_title)
    # Kit both names state and that shares nothing is a different movement; a plate that adds
    # "with Barbell" to an EZ-bar record is the same one.
    if ka and kb and not (ka & kb): return False
    if pa and pb and not (pa & pb): return False
    # A stretch is not the lift of the same name. Without this, "Iron Crosses (stretch)" and the
    # plate titled "Iron Cross" are the same words and nothing else disagrees, so the plate rule
    # has one claimant and no disagreement to catch. Two names that are the same words are the
    # same drill whatever the category (Ankle Circles drawn as Ankle Circles), so only a name that
    # differs is refused.
    if record_category in ('stretching','mobility') \
            and raw(record_name)!=raw(plate_title) \
            and not re.search(r'stretch|mobilit|flexib', plate_title.lower()):
        return False
    if wa==wb: return True
    return spelling_of_one_word(wa,wb)

# ---------- pictogram assignment ----------
RULES=[('jump-rope', r'jump rope|skip rope'),
 ('rower', r'rowing machine|row(ing)?,? (stationary|on water)|erg'),
 ('cycle', r'bicycl|cycl(e|ing)|elliptical|stair|stepmill'),
 ('run', r'running|jog|treadmill|sprint|walk|hiking|aqua'),
 ('swim', r'swim'),
 ('pullup', r'pull ?up|chin ?up|muscle ?up'),
 ('pulldown', r'pull ?down'),
 ('dip', r'\bdips?\b'),
 ('pushup', r'push ?up|press ?up'),
 ('bench-press', r'bench press|chest press|floor press|incline press|decline press|machine press'),
 ('overhead-press', r'(shoulder|military|overhead|arnold|push) press|jerk'),
 ('row', r'\brows?\b|t bar|face pull'),
 ('lunge', r'lunge|split squat|step ?up'),
 ('squat', r'squat|hack|leg press|sissy|pistol'),
 ('hinge', r'deadlift|dead lift|good morning|romanian|stiff leg|pull through'),
 ('olympic', r'\bclean\b|snatch|jerk|high pull'),
 ('hip-thrust', r'hip thrust|bridge'),
 ('back-extension', r'back extension|hyperextension|superman'),
 ('leg-raise', r'leg raise|leg lift|knee raise|knee tuck|flutter|scissor|hanging'),
 ('crunch', r'crunch|sit ?up|abdominal|v ?up|jackknife'),
 ('plank', r'plank|hold|isometric|static'),
 ('rollout', r'rollout|roller'),
 ('curl', r'curl'),
 ('triceps', r'triceps|pushdown|push ?down|skull|kickback'),
 ('lateral-raise', r'lateral raise|front raise|rear delt|reverse fly|deltoid raise|raise'),
 ('fly', r'\bfly|flye|pec deck|butterfly|crossover'),
 ('calf-raise', r'calf|calves'),
 ('shrug', r'shrink|shrug'),
 ('rotation', r'twist|rotation|wood ?chop|windmill|chop'),
 ('carry', r'carry|farmer|suitcase')]
FOLD={'wrist':'curl','neck':'stretch-stand','rollout':'plank','back-extension':'hinge','shrug':'shrug'}
def pictogram(f):
    n=f['name'].lower(); cat=f['category']; eq=f['equipment']
    if cat=='stretching':
        return 'stretch-floor' if re.search(r'lying|supine|floor|seated|sit|kneel|knee|ball',n) else 'stretch-stand'
    if cat=='cardio':
        for k,p in RULES:
            if k in ('run','cycle','rower','jump-rope','swim') and re.search(p,n): return k
        return 'run'
    if cat=='plyometrics': return 'jump'
    if cat in ('olympic weightlifting',): return 'olympic'
    for k,p in RULES:
        if k in ('run','cycle','rower','jump-rope','swim','olympic'): continue
        if re.search(p,n): return FOLD.get(k,k)
    prim=f['primaryMuscles']
    for m,k in (('chest','pushup'),('lats','row'),('middle back','row'),('quadriceps','squat'),
                ('glutes','squat'),('hamstrings','hinge'),('biceps','curl'),('triceps','triceps'),
                ('shoulders','lateral-raise'),('calves','calf-raise'),('abdominals','crunch'),
                ('traps','shrug'),('forearms','curl'),('adductors','lunge'),('abductors','lunge')):
        if m in prim: return k
    return 'squat' if eq!='body only' else 'pushup'

# ---------- met defaults ----------
def refine_pictogram(f, pic):
    """Give cardio and bodyweight movements their own drawing where the dataset names the movement.
    Name rules are hyphen tolerant ("Push-Up", "Sit-Up", "V-Up") and run for every category,
    because a kettlebell pistol squat is still a pistol squat."""
    n=f['name'].lower()
    if f['category']=='cardio':
        if re.search(r'treadmill|assault runner|incline walk', n): return 'run-treadmill'
        if re.search(r'stair|stepmill|step mill', n): return 'stair-climb'
        if re.search(r'elliptical', n): return 'elliptical'
        if re.search(r'bicycl|cycl', n): return 'cycle'
        if re.search(r'row', n): return 'rower'
        if re.search(r'burpee', n): return 'burpee'
        if re.search(r'jumping[ -]?jack', n): return 'jumping-jack'
        if re.search(r'jump rope|skip rope', n): return 'jump-rope'
        if re.search(r'swim', n): return 'swim'
        if re.search(r'walk|hik', n): return 'walk'
        return 'run'
    if re.search(r'burpee', n): return 'burpee'
    if re.search(r'jumping[ -]?jack', n): return 'jumping-jack'
    if re.search(r'wall sit', n): return 'wall-sit'
    if re.search(r'pistol', n): return 'pistol-squat'
    if re.search(r'jump rope', n): return 'jump-rope'
    if re.search(r'bench dip', n): return 'bench-dip'
    if re.search(r'side plank', n): return 'side-plank'
    if re.search(r'plank', n): return 'plank'
    if re.search(r'hollow|\bl-sit\b', n): return 'hollow-hold'
    if re.search(r'hanging|pike', n): return 'hanging-raise'
    if re.search(r'\bv[ -]?up\b|jackknife|jack knife', n): return 'v-up'
    if re.search(r'sit[ -]?up', n): return 'sit-up'
    if re.search(r'leg raise|leg lift|flutter|scissor|legs raise', n): return 'leg-raise'
    if re.search(r'handstand', n): return 'handstand'
    if re.search(r'mountain climber', n): return 'mountain-climber'
    if re.search(r'split jump|lunge jump|jump lunge', n): return 'split-jump'
    if re.search(r'bound|leap|long jump|broad', n): return 'leap'
    if re.search(r'\bdips?\b', n): return 'dip'
    if re.search(r'incline.*push[ -]?up|push[ -]?up.*incline|hands elevated', n): return 'pushup-incline'
    if re.search(r'decline.*push[ -]?up|push[ -]?up.*decline|feet elevated', n): return 'pushup-decline'
    if re.search(r'push[ -]?up|press[ -]?up', n): return 'pushup'
    if re.search(r'chin[ -]?up|pull[ -]?up|muscle[ -]?up', n): return 'pullup'
    return pic

def default_met(f, pic):
    cat=f['category']
    if cat=='stretching': return 2.3
    if cat=='plyometrics': return 7.0
    if cat=='cardio':
        n=f['name'].lower()
        if re.search(r'jump rope|skip',n): return 10.0
        # A walk is a walk whatever it is walked on. The treadmill rule used to come first,
        # so "Walking, Treadmill" was billed at the running rate, 8.3, while "Walking, Outdoor"
        # beside it was billed at 3.8: the same movement at 2.2x the cost indoors.
        if re.search(r'walk|hik',n) and not re.search(r'run|jog|sprint',n): return 3.8
        if re.search(r'run|jog|sprint|treadmill|assault',n): return 8.3
        if re.search(r'bicycl|cycl|elliptical|stair',n): return 7.0
        if re.search(r'row',n): return 7.0
        if re.search(r'swim',n): return 6.0
        if re.search(r'walk|hiking',n): return 3.8
        return 6.0
    if cat=='olympic weightlifting': return 6.0
    if cat=='strongman': return 6.0
    if cat=='powerlifting': return 5.0
    return 5.0 if f.get('mechanic')=='compound' else 3.5

def infer_patterns(f, pic):
    cat=f['category']; force=f.get('force'); n=f['name'].lower()
    if cat=='cardio': return ['Cardio']
    if cat=='stretching': return ['Stretch'] if 'stretch' in n else ['Mobility']
    if cat=='plyometrics': return ['Plyometric']
    if pic=='carry': return ['Carry']
    if pic=='rotation': return ['Rotation']
    if pic=='squat': return ['Squat']
    if pic=='lunge': return ['Lunge']
    if pic=='hinge' or pic=='hip-thrust': return ['Hinge']
    if pic=='crunch' or pic=='leg-raise' or pic=='plank': return ['Core']
    if pic in ('pushup','bench-press','overhead-press','dip'): return ['Push']
    if pic in ('pullup','pulldown','row'): return ['Pull']
    if pic in ('calf-raise','curl','triceps','lateral-raise','shrug','fly'): return ['Isolation']
    if force=='push': return ['Push']
    if force=='pull': return ['Pull']
    return ['Isolation']

HOLD_NAME=re.compile(r'plank|wall sit|dead hang|\bl-sit\b|hollow hold|carry|farmer|pinch|isometric|hold', re.I)
def timed(f, pic):
    """Seconds, not reps, only when the movement is named as a hold or a carry:
    plank, wall sit, dead hang, L-sit, hollow hold, carry, pinch, isometric.
    Everything else, including a bodyweight movement done slowly, is reps."""
    if f['category'] in ('stretching','cardio'): return True
    return bool(HOLD_NAME.search(f['name']))

def infer_patterns(f, pic):
    cat=f['category']; force=f.get('force'); n=f['name'].lower()
    if cat=='cardio': return ['Cardio']
    if cat=='stretching': return ['Stretch'] if 'stretch' in n else ['Mobility']
    if cat=='plyometrics': return ['Plyometric']
    if pic=='carry': return ['Carry']
    if pic=='rotation': return ['Rotation']
    if pic=='squat': return ['Squat']
    if pic=='lunge': return ['Lunge']
    if pic=='hinge' or pic=='hip-thrust': return ['Hinge']
    if pic=='crunch' or pic=='leg-raise' or pic=='plank': return ['Core']
    if pic in ('pushup','bench-press','overhead-press','dip'): return ['Push']
    if pic in ('pullup','pulldown','row'): return ['Pull']
    if pic in ('calf-raise','curl','triceps','lateral-raise','shrug','fly'): return ['Isolation']
    if force=='push': return ['Push']
    if force=='pull': return ['Pull']
    return ['Isolation']

HOLD=re.compile(r'plank|wall sit|dead hang|\bl-sit\b|hollow hold|isometric|static hold|carry|farmer|hold', re.I)
def main():
    ap=argparse.ArgumentParser()
    ap.add_argument('--out', default='library')
    ap.add_argument('--sources', default='/tmp/setlist-sources', help='what fetch_sources.py writes')
    a=ap.parse_args()
    fedb=json.load(open(os.path.join(a.sources,'fedb/dist/exercises.json')))
    mk=json.load(open(os.path.join(a.sources,'mk.json')))['exercises']
    ek=json.load(open(os.path.join(a.sources,'everkinetic/exercises.json')))
    amap=art_map(fedb,ek,os.path.join(a.sources,'everkinetic'))

    mkidx={}
    for m in mk:
        for n in [m['name']]+(m.get('aliases') or []): mkidx.setdefault(key(n),m)
    # Two Free Exercise DB records are also the names of different MoveKit movements, and the
    # alias join cannot tell them apart: MoveKit's "Air Bike" is an alias for the Assault Bike,
    # and its "Butterfly" is an alias for the butterfly swim. Taking those METs and patterns
    # billed an abdominal crunch at 8.0 METs and a machine chest fly at 7.0, both as cardio.
    # They are refused here so the record keeps its own default MET and its own pattern.
    JOIN_REFUSED={'Air_Bike','Butterfly'}
    def movekit(f):
        if f['id'] in JOIN_REFUSED: return None
        k=key(f['name'])
        if k in mkidx: return mkidx[k]
        for c in difflib.get_close_matches(k,list(mkidx),n=1,cutoff=0.92):
            return mkidx[c]
        return None

    lock_path=os.path.join(a.out,'id-lock.json')
    lock=json.load(open(lock_path)) if os.path.exists(lock_path) else {}
    used=set(lock.values())
    records=[]; stats={'movekit_met':0,'default_met':0,'ek':0,'pg':0,'renamed':0}
    for f in fedb:
        sid=f['id']
        if sid in lock: rid=lock[sid]
        else:
            base=slug(sid) or 'exercise'; rid=base; n=2
            while rid in used: rid=f'{base}-{n}'; n+=1
            lock[sid]=rid; used.add(rid); stats['renamed']+=1
        m=movekit(f); pic=refine_pictogram(f, pictogram(f))
        art=amap.get(sid)
        if art:
            art_id=f"ek-{art['num']}"
            # 'exact' is this movement's own drawing; 'fuzzy' is a close name match, which is a
            # drawing of a movement like this one - Incline Cable Chest Press is drawn from the
            # plate titled "Decline Chest Press". Same source, same credit line, different claim,
            # so the record carries the difference the screen has to show.
            art_src='everkinetic' if art['kind']=='exact' else 'everkinetic-similar'
            stats['ek']+=1
        else:
            art_id=f'pg-{pic}'; art_src='setlist'; stats['pg']+=1
        cat={'strength':'calisthenics' if f['equipment']=='body only' else 'strength',
             'stretching':'mobility','cardio':'cardio',
             'plyometrics':'calisthenics' if f['equipment']=='body only' else 'strength',
             'powerlifting':'strength','olympic weightlifting':'strength','strongman':'strength'}[f['category']]
        met = m['met'] if m else default_met(f,pic)
        stats['movekit_met' if m else 'default_met']+=1
        rec={'id':rid,'sourceId':f['id'],'name':f['name'],'category':cat,'sourceCategory':f['category'],
             'level':LEVEL[f['level']],
             'equipment':[EQUIP.get(f['equipment'],'Other')],
             'primary':sorted({MUSCLE[x] for x in f['primaryMuscles'] if x in MUSCLE}),
             'secondary':sorted({MUSCLE[x] for x in f['secondaryMuscles'] if x in MUSCLE}),
             'patterns':(m['movementPattern'] if m else infer_patterns(f,pic)),
             'met':round(float(met),1),'metSource':'movekit' if m else 'default',
             'timed':bool(timed(f,pic)),
             'images':[f'exercises/{art_id}-0.webp',f'exercises/{art_id}-1.webp'],
             'artSource':art_src,
             'instructions':f['instructions']}
        if cat == 'cardio':
            rec['mode'] = CARDIO_MODE.get(rid)
        if f.get('mechanic'): rec['mechanic']=f['mechanic']
        if f.get('force'): rec['force']=f['force']
        records.append(rec)
    os.makedirs(a.out,exist_ok=True)
    json.dump(lock,open(lock_path,'w'),indent=0,sort_keys=True)
    json.dump(records,open(os.path.join(a.out,'library.json'),'w'),ensure_ascii=False,separators=(',',':'))
    json.dump(amap,open(os.path.join(os.path.dirname(os.path.abspath(__file__)),'art-map.json'),'w'),indent=0)
    print(json.dumps({'records':len(records),**stats},indent=1))
    import collections
    print(collections.Counter(r['category'] for r in records))
    print(collections.Counter(r['patterns'][0] if r['patterns'] else 'none' for r in records))
    print(collections.Counter(r['artSource'] for r in records))

if __name__=='__main__': main()
