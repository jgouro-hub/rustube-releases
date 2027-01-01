//! Les sections d'un morceau (intro, break, montée, drop...) : son tempo, puis les endroits où le son change, calés sur ses phrases.
//! Du calcul seulement, pas d'apprentissage. Dans le doute, rien : une mauvaise coupe gêne plus que pas de coupe.

use crate::couplets::{self, Mel, Part};

/// À augmenter quand les sections trouvées changent : celles déjà gardées sont alors refaites.
pub const VERSION: i64 = 5;

/// Au-delà, c'est un mix : pas de tempo unique.
const MAX: f32 = 15.0 * 60.0;
const MIN: f32 = 45.0;
/// Coupures entre bandes, en hertz.
const CUTS: [f32; 5] = [60.0, 150.0, 500.0, 2000.0, 6000.0];
const BANDS: usize = CUTS.len() + 1;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Kind {
    Intro,
    /// Le rythme tourne, sans break avant.
    Groove,
    Break,
    /// Un break long : la batterie s'en va pour de bon.
    Breakdown,
    /// La tension monte vers le drop.
    Build,
    Drop,
    /// Couplet et refrain : seulement dans une chanson.
    Verse,
    Chorus,
    Outro,
}

impl Kind {
    /// Les mêmes noms que djay.
    pub fn name(self) -> &'static str {
        match self {
            Kind::Intro => "Intro",
            Kind::Groove => "Groove",
            Kind::Break => "Break",
            Kind::Breakdown => "Breakdown",
            Kind::Verse => "Verse",
            Kind::Chorus => "Chorus",
            Kind::Build => "Buildup",
            Kind::Drop => "Drop",
            Kind::Outro => "Outro",
        }
    }
}

impl Kind {
    fn letter(self) -> char {
        match self {
            Kind::Intro => 'I',
            Kind::Groove => 'G',
            Kind::Break => 'B',
            Kind::Breakdown => 'N',
            Kind::Verse => 'V',
            Kind::Chorus => 'C',
            Kind::Build => 'U',
            Kind::Drop => 'D',
            Kind::Outro => 'O',
        }
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct Section {
    /// Début et fin, en part du morceau (0 à 1).
    pub from: f32,
    pub to: f32,
    pub kind: Kind,
    pub bars: u32,
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Shape {
    pub bpm: f32,
    pub list: Vec<Section>,
}

impl Shape {
    /// L'inverse de `pack`, sans le compte des mesures.
    pub fn unpack(t: &str) -> Option<Self> {
        let (bpm, l) = t.split_once('|')?;
        let at: Vec<(Kind, f32)> = l.split(' ').filter_map(|s| {
            let k = [Kind::Intro, Kind::Groove, Kind::Break, Kind::Breakdown, Kind::Verse, Kind::Chorus, Kind::Build, Kind::Drop, Kind::Outro].into_iter().find(|k| s.starts_with(k.letter()))?;
            Some((k, s[1..].parse::<f32>().ok()? / 1000.0))
        }).collect();
        let list = at.iter().enumerate().map(|(i, (kind, from))| Section { from: *from, to: at.get(i + 1).map_or(1.0, |n| n.1), kind: *kind, bars: 0 }).collect();
        Some(Self { bpm: bpm.parse().ok()?, list })
    }

    /// « 174.0|I0 D250 O900 » : tempo, puis chaque section et son début en millièmes.
    pub fn pack(&self) -> String {
        let l: Vec<String> = self.list.iter().map(|s| format!("{}{}", s.kind.letter(), (s.from * 1000.0).round() as u32)).collect();
        format!("{:.1}|{}", self.bpm, l.join(" "))
    }

    pub fn at(&self, x: f32) -> Option<&Section> {
        self.list.iter().find(|s| x >= s.from && x < s.to)
    }

    /// Les débuts de phrase (8 mesures) à l'intérieur des sections.
    pub fn phrases(&self) -> Vec<f32> {
        let mut out = Vec::new();
        for s in self.list.iter().filter(|s| s.bars > 8) {
            let step = (s.to - s.from) * 8.0 / s.bars as f32;
            let n = (s.bars - 1) / 8;
            // l'intro ne commence pas toujours sur une phrase, mais elle finit sur une
            out.extend((1..=n).map(|k| if s.kind == Kind::Intro { s.to - k as f32 * step } else { s.from + k as f32 * step }).filter(|x| *x > s.from + step * 0.2));
        }
        out
    }

    /// Le prochain drop (ou refrain, dans une chanson) après `x`, ou le premier s'il n'y en a plus.
    pub fn next_drop(&self, x: f32) -> Option<&Section> {
        let mut drops = self.list.iter().filter(|s| matches!(s.kind, Kind::Drop | Kind::Chorus));
        drops.clone().find(|s| s.from > x + 0.002).or_else(|| drops.next())
    }
}

/// La grille trouvée par l'analyse : elle n'est pas dans la forme rangée, on la demande à part.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Grid {
    /// Durée d'un temps, en secondes.
    pub beat: f32,
    /// Un « 1 » : le premier de la grille, en secondes depuis le début.
    pub one: f32,
    /// Ce que vaut chacune des quatre places de la mesure comme « 1 », à partir de celle retenue.
    pub scores: [f32; 4],
    /// La durée écoutée, en secondes : celle sur laquelle les sections sont comptées de 0 à 1.
    pub total: f32,
}

/// Écoute le morceau en même temps que l'onde : le niveau de chaque bande, 100 fois par seconde.
pub struct Ear {
    ch: usize,
    k: [f32; BANDS - 1],
    low: [[f32; 2]; BANDS - 1],
    mono: f32,
    c: usize,
    sum: [f32; BANDS],
    n: usize,
    hop: usize,
    rate: f32,
    frames: Vec<[f32; BANDS]>,
    mel: Mel,
}

impl Ear {
    pub fn new(channels: u16, rate: u32) -> Self {
        let rate = rate.max(8000) as f32;
        Self { ch: channels.max(1) as usize, k: CUTS.map(|f| 1.0 - (-std::f32::consts::TAU * f / rate).exp()), low: Default::default(), mono: 0.0, c: 0, sum: [0.0; BANDS], n: 0, hop: (rate / 100.0) as usize, rate, frames: Vec::new(), mel: Mel::new(rate, MAX) }
    }

    pub fn hear(&mut self, s: f32) {
        self.mono += s;
        self.c += 1;
        if self.c < self.ch {
            return;
        }
        let x = self.mono / self.ch as f32;
        (self.mono, self.c) = (0.0, 0);
        self.mel.hear(x);
        let mut under = 0.0;
        for b in 0..BANDS - 1 {
            let l = &mut self.low[b];
            l[0] += self.k[b] * (x - l[0]);
            l[1] += self.k[b] * (l[0] - l[1]);
            let v = l[1] - under;
            self.sum[b] += v * v;
            under = l[1];
        }
        self.sum[BANDS - 1] += (x - under) * (x - under);
        self.n += 1;
        if self.n == self.hop {
            if (self.frames.len() as f32) < MAX * 101.0 {
                self.frames.push(self.sum.map(|e| e / self.hop as f32));
            }
            (self.sum, self.n) = ([0.0; BANDS], 0);
        }
    }

    /// `None` : trop court, trop long, ou pas de tempo assez net.
    pub fn shape(&self) -> Option<Shape> {
        self.shape_and_grid().map(|x| x.0)
    }

    /// Les sections, et la grille sur laquelle elles ont été posées.
    pub fn shape_and_grid(&self) -> Option<(Shape, Grid)> {
        analyse(&self.frames, self.hop as f32 / self.rate, &self.mel)
    }
}

/// Les coups : la hausse de chaque bande d'un instant à l'autre. `[tous, graves]`.
fn onsets(db: &[[f32; BANDS]]) -> [Vec<f32>; 2] {
    let rise = |i: usize, b: usize| if i < 2 { 0.0 } else { (db[i][b] - db[i - 2][b]).max(0.0) };
    let mut all: Vec<f32> = (0..db.len()).map(|i| (0..BANDS).map(|b| rise(i, b)).sum()).collect();
    let mut low: Vec<f32> = (0..db.len()).map(|i| rise(i, 0) + rise(i, 1)).collect();
    for v in [&mut all, &mut low] {
        // l'écart à la moyenne locale : un passage fort ne compte pas plus qu'un autre
        let mut sums = vec![0.0f64; v.len() + 1];
        for i in 0..v.len() {
            sums[i + 1] = sums[i] + v[i] as f64;
        }
        let w = 50;
        *v = (0..v.len())
            .map(|i| {
                let (a, b) = (i.saturating_sub(w), (i + w).min(v.len()));
                (v[i] - ((sums[b] - sums[a]) / (b - a) as f64) as f32 * 1.2).max(0.0)
            })
            .collect();
    }
    [all, low]
}

/// Force et phase d'une pulsation de `f` coups par image dans `v`.
fn pulse(v: &[f32], f: f64) -> (f64, f64) {
    let (s, c) = (f * std::f64::consts::TAU).sin_cos();
    let (mut x, mut y, mut re, mut im) = (1.0f64, 0.0f64, 0.0, 0.0);
    for o in v {
        re += *o as f64 * x;
        im += *o as f64 * y;
        (x, y) = (x * c - y * s, x * s + y * c);
    }
    (re.hypot(im), im.atan2(re) / std::f64::consts::TAU)
}

/// Durée d'un temps et place du premier, en images.
fn tempo(all: &[f32], low: &[f32], hop: f32) -> Option<(f64, f64)> {
    let total: f64 = all.iter().map(|x| *x as f64).sum();
    if total <= 0.0 {
        return None;
    }
    let acf = |lag: f64| {
        let l = lag as usize;
        let k = (lag - l as f64) as f32;
        (0..all.len().saturating_sub(l + 1)).map(|i| all[i] * (all[i + l] * (1.0 - k) + all[i + l + 1] * k)).sum::<f32>() as f64
    };
    let lag = |bpm: f64| 60.0 / bpm / hop as f64;
    let zero = acf(0.0).max(1e-9);
    // jusqu'à 210 : le hardtek et la tribe vont vite
    let mut tries: Vec<(f64, f64)> = (0..268)
        .map(|i| {
            let bpm = 66.0 * 2f64.powf(i as f64 / 160.0);
            let l = lag(bpm);
            let far = ((bpm / 128.0).log2() / 0.75).powi(2) / 2.0;
            ((acf(l) + 0.7 * acf(l * 2.0) + 0.7 * acf(l * 4.0)) / zero * (-far).exp(), bpm)
        })
        .collect();
    tries.sort_by(|a, b| b.0.total_cmp(&a.0));
    let mut kept: Vec<(f64, f64)> = Vec::new();
    for t in tries {
        if kept.len() < 3 && kept.iter().all(|k| (k.1 / t.1).log2().abs() > 0.04) {
            kept.push(t);
        }
    }
    // le morceau entier fixe le tempo au centième : un dixième d'écart, et la grille a glissé d'un demi-temps à la fin
    let top = kept[0].0;
    let fine = |(score, bpm): (f64, f64)| {
        let force = |b: f64| [1.0, 2.0, 4.0].iter().map(|h| pulse(all, h / lag(b)).0).sum::<f64>();
        let mut best = (0.0, bpm);
        for i in -60..=60 {
            let b = bpm * (1.0 + i as f64 * 0.0004);
            let f = force(b);
            if f > best.0 {
                best = (f, b);
            }
        }
        let around = best.1;
        for i in -10..=10 {
            let b = around * (1.0 + i as f64 * 0.00004);
            let f = force(b);
            if f > best.0 {
                best = (f, b);
            }
        }
        (best.0 / total * (score / top), best.1)
    };
    let mut best = kept.into_iter().map(fine).max_by(|a, b| a.0.total_cmp(&b.0))?;
    // les graves battent bien plus fort au double : c'était la moitié du vrai tempo
    let hit = |b: f64| pulse(low, 1.0 / lag(b)).0;
    if std::env::var("SECTIONS_DEBUG").is_ok() {
        eprintln!("graves {:.2} : x2 {:.2} x1.5 {:.2} x1.33 {:.2} x0.5 {:.2}", best.1, hit(best.1 * 2.0) / hit(best.1), hit(best.1 * 1.5) / hit(best.1), hit(best.1 * 4.0 / 3.0) / hit(best.1), hit(best.1 / 2.0) / hit(best.1));
    }
    if (75.0..105.0).contains(&best.1) && hit(best.1 * 2.0) > 2.5 * hit(best.1) {
        best.1 *= 2.0;
    }
    let beat = lag(best.1);

    // la phase : là où tombent les coups, les graves d'abord
    const N: usize = 48;
    let (ta, tl) = (total, low.iter().map(|x| *x as f64).sum::<f64>().max(1e-9));
    let fold = |from: usize, to: usize| {
        let mut f = [0.0f64; N];
        for i in from..to {
            f[((i as f64 / beat).fract() * N as f64) as usize % N] += all[i] as f64 / ta + 1.5 * low[i] as f64 / tl;
        }
        // un coup n'est pas toujours joué au centième près
        let soft: [f64; N] = std::array::from_fn(|k| (0..5).map(|d| f[(k + N + d - 2) % N] * [0.5, 0.8, 1.0, 0.8, 0.5][d]).sum());
        let m = soft.iter().sum::<f64>() / N as f64;
        soft.map(|x| x - m)
    };
    let whole = fold(0, all.len());
    let k = (0..N).max_by(|a, b| whole[*a].total_cmp(&whole[*b]))?;

    // la grille tient-elle du début à la fin ? chaque quart de minute doit battre comme l'ensemble, au même endroit
    let w = (15.0 / hop) as usize;
    let beat_at = pulse(all, 1.0 / beat).1;
    let (mut ok, mut n) = (0, 0);
    for a in (0..all.len()).step_by(w) {
        let b = (a + w).min(all.len());
        let sum: f64 = all[a..b].iter().map(|x| *x as f64).sum();
        if b - a < w / 2 || sum < total * (b - a) as f64 / all.len() as f64 * 0.3 {
            continue; // un passage sans rythme ne dit rien
        }
        let part = fold(a, b);
        let like = |d: usize| (0..N).map(|k| whole[k] * part[(k + d) % N]).sum::<f64>();
        let most = (0..N).map(like).fold(0.0, f64::max);
        let here = like(0).max(like(1)).max(like(N - 1));
        let size = |v: &[f64; N]| v.iter().map(|x| x * x).sum::<f64>().sqrt();
        n += 1;
        // un passage à demi-vitesse frappe autrement, mais sa pulsation reste en place
        let (force, ph) = pulse(&all[a..b], 1.0 / beat);
        let off = (ph + a as f64 / beat - beat_at).rem_euclid(1.0);
        ok += (here > 0.8 * most && here > 0.45 * size(&whole) * size(&part) || force / sum > 0.12 && off.min(1.0 - off) < 0.14) as usize;
    }
    if std::env::var("SECTIONS_DEBUG").is_ok() {
        eprintln!("bpm {:.2} force {:.3} grille {ok}/{n}", best.1, best.0);
    }
    (n >= 2 && ok * 10 >= n * 6).then_some((beat, (k as f64 + 0.5) / N as f64 * beat))
}

/// Le premier temps, calé sur la grosse caisse. Une basse à contretemps (hardtek, tribe) frappe parfois plus fort qu'elle ;
/// mais seule la grosse caisse claque dans le médium, en retombe aussitôt et laisse le grave derrière elle.
fn kick(db: &[[f32; BANDS]], beat: f64, first: f64, hop: f32) -> f64 {
    const N: usize = 48;
    let (mut sum, mut n) = ([[0.0f32; 2]; N], [0.0f32; N]);
    for (i, f) in db.iter().enumerate() {
        let k = (((i as f64 + 0.5 - first) / beat).rem_euclid(1.0) * N as f64) as usize % N;
        sum[k][0] += f[1];
        sum[k][1] += f[2];
        n[k] += 1.0;
    }
    let ms = beat * hop as f64 * 1000.0;
    // niveau moyen de `a` à `b` millisecondes après la place `at`, en part de temps
    let mean = |band: usize, at: f64, a: i32, b: i32| {
        let l: Vec<usize> = (a..b).step_by(3).map(|t| ((at + t as f64 / ms).rem_euclid(1.0) * N as f64) as usize % N).filter(|k| n[*k] > 0.0).collect();
        l.iter().map(|k| sum[*k][band] / n[*k]).sum::<f32>() / l.len().max(1) as f32
    };
    // une hausse du grave partie du silence n'a pas de mesure : au-delà de 6 dB elle ne prouve rien de plus
    let dive = |at: f64| (mean(1, at, 0, 35) - mean(1, at, 70, 130)) + (mean(0, at, 40, 110) - mean(0, at, -60, -10)).clamp(-6.0, 6.0);
    let best = |at: f64| [-1.0, 0.0, 1.0].iter().map(|d| dive(at + d / N as f64)).fold(f32::MIN, f32::max);
    let gain = best(0.5) - best(0.0);
    if std::env::var("SECTIONS_DEBUG").is_ok() {
        eprintln!("kick : à contretemps {gain:+.1}");
    }
    if gain > OFF { (first + beat / 2.0).rem_euclid(beat) } else { first }
}

/// De combien la grosse caisse doit être plus nette à contretemps pour y déplacer la grille, en décibels.
/// Sur 88 vrais morceaux : 6 pour les deux mal calés, 1,5 au plus pour les autres.
const OFF: f32 = 3.5;

fn analyse(frames: &[[f32; BANDS]], hop: f32, mel: &Mel) -> Option<(Shape, Grid)> {
    let secs = frames.len() as f32 * hop;
    if !(MIN..MAX).contains(&secs) {
        return None;
    }
    let mut means = frames.iter().map(|f| f.iter().sum::<f32>()).collect::<Vec<_>>();
    means.sort_by(f32::total_cmp);
    let loud = means[means.len() * 9 / 10];
    if loud <= 1e-9 {
        return None;
    }
    // 50 dB sous les passages forts, c'est du silence
    let db: Vec<[f32; BANDS]> = frames.iter().map(|f| f.map(|e| 10.0 * (e / loud + 1e-5).log10())).collect();
    let [all, low] = onsets(&db);
    let (beat, first) = tempo(&all, &low, hop)?;
    let first = kick(&db, beat, first, hop);

    // un temps après l'autre : niveau de chaque bande, et coups
    let count = ((frames.len() as f64 - first) / beat) as usize;
    if count < 64 {
        return None;
    }
    let edge = |i: usize| ((first + i as f64 * beat) as usize).min(frames.len());
    let mean = |a: usize, b: usize, v: &dyn Fn(usize) -> f32| (a..b).map(v).sum::<f32>() / (b - a).max(1) as f32;
    // un peu avant le temps : l'attaque fait partie de lui
    let span = |i: usize| (edge(i).saturating_sub(3), edge(i + 1).saturating_sub(3).max(edge(i) + 1).min(frames.len()));
    let power: Vec<[f32; BANDS]> = (0..count).map(|i| { let (a, b) = span(i); std::array::from_fn(|k| mean(a, b, &|j| frames[j][k]) / loud) }).collect();
    let mut feat: Vec<[f32; BANDS + 2]> = (0..count)
        .map(|i| {
            let (a, b) = span(i);
            let mut f = [0.0; BANDS + 2];
            for (k, x) in f.iter_mut().enumerate().take(BANDS) {
                *x = 10.0 * (power[i][k] + 1e-5).log10();
            }
            f[BANDS] = mean(a, b, &|j| all[j]);
            f[BANDS + 1] = mean(a, b, &|j| low[j]);
            f
        })
        .collect();
    let bass: Vec<f32> = feat.iter().map(|f| 10.0 * (10f32.powf(f[0] / 10.0) + 10f32.powf(f[1] / 10.0)).log10()).collect();
    let level: Vec<f32> = feat.iter().map(|f| 10.0 * f[..BANDS].iter().map(|x| 10f32.powf(x / 10.0)).sum::<f32>().log10()).collect();
    let high: Vec<f32> = feat.iter().map(|f| (f[3] + f[4] + f[5]) / 3.0).collect();
    let kicks: Vec<f32> = feat.iter().map(|f| f[BANDS + 1]).collect();
    // chaque trait pèse pareil, sans gonfler ceux qui ne bougent pas
    for k in 0..BANDS + 2 {
        let m = feat.iter().map(|f| f[k]).sum::<f32>() / count as f32;
        let d = (feat.iter().map(|f| (f[k] - m).powi(2)).sum::<f32>() / count as f32).sqrt().max(if k < BANDS { 3.0 } else { 0.3 });
        let w = if k < 2 { 1.4 } else { 1.0 };
        feat.iter_mut().for_each(|f| f[k] = (f[k] - m) / d * w);
    }

    let new = novelty(&feat);
    let of = |v: &[f32], a: usize, b: usize| v[a..b].iter().sum::<f32>() / (b - a).max(1) as f32;
    let top = |v: &[f32]| {
        let mut s = v.to_vec();
        s.sort_by(f32::total_cmp);
        s[s.len() * 4 / 5]
    };
    let (tb, tl, tk) = (top(&bass), top(&level), top(&kicks).max(0.01));
    let body = body(&bass, &level, &high, &kicks);
    // le « 1 » : la mesure le dit d'abord ; les coupes du morceau pris en entier, là où elles tombent, départagent
    let free = cut(&new, true, true, None);
    let mut votes = [0.0f32; 4];
    free[1..free.len() - 1].iter().for_each(|c| votes[c % 4] += 1.0 / (free.len() - 2) as f32);
    let (bar1, scores) = one(&power, votes);
    let zones = zones(&body, &new, bar1);
    let mut cuts = vec![0];
    for z in &zones {
        cuts.extend(cut(&new[z.a..z.b], z.a == 0, z.b == count, Some((bar1 + 4 - z.a % 4) % 4)).iter().skip(1).map(|c| z.a + c));
    }
    let segs: Vec<Seg> = cuts
        .windows(2)
        .map(|w| {
            let (a, b) = (w[0], w[1]);
            let q = ((b - a) / 3).max(1);
            let full = zones.iter().any(|z| z.full && z.a <= a && b <= z.b);
            Seg { a, b, full, bass: of(&bass, a, b) - tb, level: of(&level, a, b) - tl, kick: of(&kicks, a, b) / tk, rise: of(&high, b - q, b) - of(&high, a, a + q) }
        })
        .collect();
    let mut segs = segs;
    hollow(&mut segs);
    let mut kinds = name(&segs);
    // la montée occupe souvent la fin d'un break, sans coupe franche : les aigus y grimpent
    let mut i = 1;
    while i < segs.len() {
        let (a, b) = (segs[i - 1].a, segs[i - 1].b);
        if kinds[i] == Kind::Drop && kinds[i - 1] == Kind::Break {
            let climb = |l: usize| of(&high, b - l / 3, b) - of(&high, b - l, b - l + l / 3);
            if let Some(l) = [32, 16].into_iter().find(|l| b - a >= l + 16 && climb(*l) > 3.0) {
                let s = &mut segs[i - 1];
                s.b = b - l;
                let up = Seg { a: b - l, b, rise: climb(l), ..*s };
                segs.insert(i, up);
                kinds.insert(i, Kind::Build);
                i += 1;
            }
        }
        i += 1;
    }
    if std::env::var("SECTIONS_DEBUG").is_ok() {
        for (s, k) in segs.iter().zip(&kinds) {
            eprintln!("  {:>4} +{:<3} {:7} basses {:5.1} niveau {:5.1} kick {:.2} monte {:4.1}", s.a, s.b - s.a, k.name(), s.bass, s.level, s.kick, s.rise);
        }
    }
    if std::env::var("SECTIONS_DEBUG").is_ok() {
        eprintln!("GRILLE {} {} {count} {bar1}", first * hop as f64, beat * hop as f64);
    }
    let beats: Vec<f32> = (bar1..=count).map(|i| ((first + i as f64 * beat) * hop as f64) as f32).collect();
    let song = mel.parts(&beats);
    if let (Some(s), Ok(p)) = (&song, std::env::var("SECTIONS_DUMP")) {
        let l: String = s.traits.iter().zip(&s.odds).map(|(t, o)| t.iter().chain(o).map(|x| x.to_string()).collect::<Vec<_>>().join(" ") + "\n").collect();
        let _ = std::fs::write(p, format!("{} {}\n{l}", beats[0], beats[1] - beats[0]));
        eprintln!("  {}", s.parts.iter().map(|p| match p { Part::Verse => 'c', Part::Chorus => 'R', Part::Other => '.' }).collect::<String>());
    }
    if let Some(s) = song.filter(|s| s.sung((beat * 4.0) as f32 * hop) && !club(&segs, &kinds, 60.0 / (beat as f32 * hop))) {
        (segs, kinds) = sing(&couplets::blocks(&s.parts), bar1, count, &new, &segs, &kinds);
    }
    // quelques temps de silence au bord du fichier ne font pas une section
    if segs.len() > 2 && segs[0].b < 8 {
        kinds[0] = kinds[1];
    }
    let l = segs.len();
    if l > 2 && segs[l - 1].b - segs[l - 1].a < 8 {
        kinds[l - 1] = kinds[l - 2];
    }
    // une coupe entre deux sections du même nom n'apprend rien
    let mut runs: Vec<(usize, usize, Kind)> = Vec::new();
    for (s, k) in segs.iter().zip(kinds) {
        match runs.last_mut() {
            Some(l) if l.2 == k => l.1 = s.b,
            _ => runs.push((s.a, s.b, k)),
        }
    }
    let long = |a: usize, b: usize| ((b - a) as f32 / 4.0).round() as u32;
    for s in runs.iter_mut().filter(|s| s.2 == Kind::Break && long(s.0, s.1) >= LONG) {
        s.2 = Kind::Breakdown;
    }
    // les noms sont donnés : seules les bornes se calent sur les phrases
    let starts: Vec<usize> = runs.iter().skip(1).map(|s| s.0).collect();
    for (i, at) in phrased(&starts, bar1, sound(frames), first, beat, count).into_iter().enumerate() {
        (runs[i].1, runs[i + 1].0) = (at, at);
    }
    let end = frames.len() as f64;
    let part = |i: usize| ((first + i as f64 * beat) / end) as f32;
    let list: Vec<Section> = runs.iter().map(|&(a, b, kind)| Section { from: if a == 0 { 0.0 } else { part(a) }, to: if b == count { 1.0 } else { part(b) }, kind, bars: long(a, b) }).collect();
    // d'un seul bloc : son tempo et ses phrases restent utiles
    let grid = Grid { beat: (beat * hop as f64) as f32, one: ((first + bar1 as f64 * beat) * hop as f64) as f32, scores: std::array::from_fn(|k| scores[(bar1 + k) % 4]), total: (end * hop as f64) as f32 };
    (list.len() > 1 || list[0].kind == Kind::Groove).then_some((Shape { bpm: (60.0 / (beat * hop as f64)) as f32, list }, grid))
}

/// Ce qui trahit le « 1 », à chacune des quatre places de la mesure à partir de lui. Réglé sur 68 morceaux battus par Beat This!.
/// Les graves y sont plus forts ; une cymbale y éclate, absente des deux mesures d'avant ; et les graves se taisent juste avant lui.
const ONE: [[f32; 4]; 3] = [[0.346, -0.021, -0.149, -0.177], [0.772, -0.340, -0.347, -0.085], [-0.375, -0.047, -0.314, 0.736]];
/// Ce que pèse l'avis des coupes face à celui de la mesure.
const CUTS_SAY: f32 = 0.3;

/// La place du « 1 » dans la mesure. `power` : le niveau de chaque bande à chaque temps ; `votes` : la part des coupes à chaque place.
fn one(power: &[[f32; BANDS]], votes: [f32; 4]) -> (usize, [f32; 4]) {
    let db = |x: f32| 10.0 * (x + 1e-4).log10();
    let low: Vec<f32> = power.iter().map(|p| db(p[0] + p[1])).collect();
    let high: Vec<f32> = power.iter().map(|p| db(p[BANDS - 1])).collect();
    let all: Vec<f32> = power.iter().map(|p| db(p.iter().sum())).collect();
    // ce qui dépasse le même temps des deux mesures d'avant
    let more = |v: &[f32], i: usize, sign: f32| if i < 8 { 0.0 } else { (sign * v[i] - (sign * v[i - 4]).max(sign * v[i - 8])).max(0.0) };
    let mut sum = [[0.0f32; 4]; 3];
    let mut n = 0;
    // par blocs de seize mesures ; un bloc presque muet ne dit rien
    for a in (0..power.len().saturating_sub(63)).step_by(64) {
        if all[a..a + 64].iter().sum::<f32>() / 64.0 < -30.0 {
            continue;
        }
        n += 16;
        for i in a..a + 64 {
            sum[0][i % 4] += low[i];
            sum[1][i % 4] += (more(&high, i, 1.0) - if i > 0 { more(&high, i - 1, 1.0) } else { 0.0 }).max(0.0);
            sum[2][i % 4] += more(&low, i, -1.0);
        }
    }
    let score: [f32; 4] = std::array::from_fn(|c| {
        let bar: f32 = (0..3).map(|f| (0..4).map(|k| ONE[f][k] * sum[f][(c + k) % 4]).sum::<f32>()).sum();
        bar / n.max(1) as f32 + CUTS_SAY * votes[c]
    });
    if std::env::var("SECTIONS_DEBUG").is_ok() {
        eprintln!("un : mesure+coupes {score:.2?} coupes {votes:.2?}");
    }
    ((0..4).max_by(|a, b| score[*a].total_cmp(&score[*b]).then(b.cmp(a))).unwrap_or(0), score)
}

/// La première image où l'on entend quelque chose : 40 dB sous les passages forts.
fn sound(frames: &[[f32; BANDS]]) -> usize {
    let all: Vec<f32> = frames.iter().map(|f| f.iter().sum()).collect();
    let mut s = all.clone();
    s.sort_by(f32::total_cmp);
    let loud = s.get(s.len() * 9 / 10).copied().unwrap_or(0.0);
    all.iter().position(|x| *x > loud * 1e-4).unwrap_or(0)
}

/// Une phrase : huit mesures, en temps.
const PHRASE: i64 = 32;
/// Une section ne glisse pas de plus de deux mesures pour rejoindre sa phrase.
const SLIDE: i64 = 8;

/// Les débuts de section (en temps) ramenés sur les phrases de huit mesures. Où commencent les phrases ? Chaque début de section donne
/// une voix à sa place parmi les huit mesures comptées depuis le « 1 » ; le début du fichier en donne une, s'il tombe sur un « 1 ».
/// À égalité, la première place. Sur 39 morceaux jugés par CUE-DETR et Beat This!, 168 sections sur 238 tombent sur une phrase, contre 140 sans cela.
fn phrased(starts: &[usize], bar1: usize, sound: usize, first: f64, beat: f64, count: usize) -> Vec<usize> {
    let one = bar1 as i64;
    let mut votes = [0u32; 8];
    for s in starts {
        let bar = ((*s as i64 - one) as f64 / 4.0).round_ties_even() as i64;
        votes[bar.rem_euclid(8) as usize] += 1;
    }
    // le premier temps à partir du premier son ; un quart de temps de retard est permis
    let n = ((sound as f64 - first) / beat - bar1 as f64 - 0.25).ceil() as i64;
    if n.rem_euclid(4) == 0 {
        votes[(n / 4).rem_euclid(8) as usize] += 1;
    }
    let best = (0..8).max_by(|a, b| votes[*a].cmp(&votes[*b]).then(b.cmp(a))).unwrap_or(0) as i64;
    let line = one + 4 * best;
    let mut out: Vec<usize> = starts
        .iter()
        .map(|s| {
            let d = (*s as i64 - line + PHRASE / 2).rem_euclid(PHRASE) - PHRASE / 2;
            let to = *s as i64 - d;
            if d.abs() <= SLIDE && to > 0 && to < count as i64 { to as usize } else { *s }
        })
        .collect();
    // deux débuts sur la même ligne videraient une section : ceux-là restent où ils étaient
    while let Some(i) = (1..out.len()).find(|i| out[*i] <= out[i - 1]) {
        if (out[i - 1], out[i]) == (starts[i - 1], starts[i]) {
            break; // déjà ainsi avant nous
        }
        (out[i - 1], out[i]) = (starts[i - 1], starts[i]);
    }
    out
}

/// Un break devient un breakdown à partir de 12 mesures.
const LONG: u32 = 12;

/// Les sections d'une chanson : couplets et refrains ; entre eux, ce que l'analyse du rythme avait trouvé.
fn sing(blocks: &[(Part, usize, usize)], bar1: usize, count: usize, new: &[f32], segs: &[Seg], kinds: &[Kind]) -> (Vec<Seg>, Vec<Kind>) {
    // la mesure près : la coupe va là où le son change le plus
    let snap = |bar: usize| {
        let at = bar1 + bar * 4;
        [at.saturating_sub(4), at, at + 4].into_iter().filter(|i| *i < count && i % 4 == bar1).max_by(|a, b| { let w = |i: usize| around(new, i) - i.abs_diff(at) as f32 * 0.05; w(*a).total_cmp(&w(*b)) }).unwrap_or(at.min(count - 1))
    };
    let known = |b: &&(Part, usize, usize)| b.0 != Part::Other;
    let first = blocks.iter().position(|b| known(&b)).unwrap_or(0);
    let last = blocks.iter().rposition(|b| known(&b)).unwrap_or(0);
    let (mut s, mut k) = (Vec::new(), Vec::new());
    let mut a = 0;
    for (i, (part, _, to)) in blocks.iter().enumerate() {
        let b = if i + 1 == blocks.len() { count } else { snap(*to).max(a + 1) };
        s.push(Seg { a, b, full: false, bass: 0.0, level: 0.0, kick: 0.0, rise: 0.0 });
        k.push(match part {
            Part::Verse => Kind::Verse,
            Part::Chorus => Kind::Chorus,
            Part::Other if i < first => Kind::Intro,
            Part::Other if i > last => Kind::Outro,
            // un creux reste un break ; le reste (pont, solo) n'a pas de nom sûr
            Part::Other => {
                let hollow = segs.iter().zip(kinds).filter(|x| *x.1 == Kind::Break).map(|(s, _)| s.b.min(b).saturating_sub(s.a.max(a))).sum::<usize>();
                if hollow * 2 > b - a { Kind::Break } else { Kind::Groove }
            }
        });
        a = b;
    }
    (s, k)
}

/// À chaque temps, combien ce qui suit diffère de ce qui précède.
fn novelty<const N: usize>(f: &[[f32; N]]) -> Vec<f32> {
    let mut sums = vec![[0.0f32; N]];
    for x in f {
        let l = *sums.last().unwrap_or(&[0.0; N]);
        sums.push(std::array::from_fn(|k| l[k] + x[k]));
    }
    let gap = |i: usize, w: usize| {
        let (a, b) = (i.saturating_sub(w), (i + w).min(f.len()));
        if i - a < 4 || b - i < 4 {
            return 0.0;
        }
        (0..N).map(|k| ((sums[b][k] - sums[i][k]) / (b - i) as f32 - (sums[i][k] - sums[a][k]) / (i - a) as f32).powi(2)).sum::<f32>().sqrt()
    };
    // large pour voir les sections, serré pour tomber sur le bon temps
    (0..f.len()).map(|i| 0.65 * gap(i, 16) + 0.35 * gap(i, 4)).collect()
}

/// À chaque temps, le corps du morceau est-il là ? Positif : oui. Basses et volume face à ses passages pleins, sur deux mesures.
fn body(bass: &[f32], level: &[f32], high: &[f32], kicks: &[f32]) -> Vec<f32> {
    let n = bass.len();
    // en puissance : une ligne de basse qui saute des temps reste une ligne de basse
    let wide = |v: &[f32], w: usize| -> Vec<f32> { (0..n).map(|i| { let (a, b) = (i.saturating_sub(w), (i + w).min(n)); 10.0 * (v[a..b].iter().map(|x| 10f32.powf(x / 10.0)).sum::<f32>() / (b - a) as f32).log10() }).collect() };
    let near = |v: &[f32], w: usize| -> Vec<f32> { (0..n).map(|i| { let (a, b) = (i.saturating_sub(w), (i + w).min(n)); v[a..b].iter().sum::<f32>() / (b - a) as f32 }).collect() };
    let most = |v: &[f32]| { let mut s = v.to_vec(); s.sort_by(f32::total_cmp); s[n * 3 / 4] };
    let (b, l, h, k) = (wide(bass, 3), wide(level, 3), near(high, 4), near(kicks, 6));
    let (tb, tl, th, tk) = (most(&b), most(&l), most(&h), most(&k).max(0.01));
    (0..n)
        .map(|i| {
            let low = ((b[i] - tb + 6.0) / 3.0).clamp(-1.6, 1.0);
            let all = ((l[i] - tl + 4.0) / 2.0).clamp(-1.6, 1.0);
            // une nappe de basse seule, sans batterie ni aigus : le corps est parti quand même
            let bare = ((k[i] / tk - 0.45) / 0.15).max((h[i] - th + 6.0) / 3.0).clamp(-1.0, 1.0);
            ((low + all) / 2.0).min(if bare < 0.0 { bare } else { 1.0 })
        })
        .collect()
}

struct Zone {
    a: usize,
    b: usize,
    full: bool,
}

/// Le morceau en zones pleines et creuses. Un trou de moins de trois mesures est une respiration, pas un break.
fn zones(body: &[f32], new: &[f32], one: usize) -> Vec<Zone> {
    const TURN: f32 = 4.5;
    let n = body.len();
    let mut s = [body[0], -body[0]];
    let mut from: Vec<[usize; 2]> = Vec::new();
    for x in &body[1..] {
        let b: [usize; 2] = std::array::from_fn(|k| if s[1 - k] - TURN > s[k] { 1 - k } else { k });
        s = std::array::from_fn(|k| s[b[k]] - if b[k] == k { 0.0 } else { TURN } + if k == 0 { *x } else { -*x });
        from.push(b);
    }
    let mut k = (s[1] > s[0]) as usize;
    let mut marks = vec![k];
    for b in from.iter().rev() {
        k = b[k];
        marks.push(k);
    }
    marks.reverse();
    let edges: Vec<usize> = (1..n).filter(|i| marks[*i] != marks[*i - 1]).collect();
    // les sections changent sur le « 1 » : seuls les débuts de mesure sont candidats
    let near = |i: usize| (i.saturating_sub(5)..=(i + 5).min(n - 1)).filter(|j| j % 4 == one);
    let worth = |i: usize, j: usize| around(new, j) - i.abs_diff(j) as f32 * 0.04;
    let mut out: Vec<Zone> = Vec::new();
    for i in std::iter::once(0).chain(edges) {
        // au temps près : là où le son change le plus
        let at = if i == 0 { 0 } else { near(i).max_by(|a, b| worth(i, *a).total_cmp(&worth(i, *b))).unwrap_or(i) };
        if let Some(z) = out.last_mut() {
            z.b = at.max(z.a + 1);
        }
        let a = out.last().map_or(0, |z| z.b);
        out.push(Zone { a, b: n, full: marks[i] == 0 });
    }
    // un éclat ou un trou de deux mesures ne change pas de section
    let mut i = 1;
    while i + 1 < out.len() {
        if out[i].b - out[i].a < if out[i].full { 12 } else { 9 } {
            out[i - 1].b = out[i + 1].b;
            out.drain(i..i + 2);
        } else {
            i += 1;
        }
    }
    out
}

/// Le changement autour d'un début de mesure : son pic tombe parfois un temps à côté (une basse qui traîne, une levée).
/// À deux temps, il est aussi près de la mesure voisine : il compte moins.
fn around(new: &[f32], j: usize) -> f32 {
    let at = |d: isize| new.get((j as isize + d).max(0) as usize).copied().unwrap_or(0.0);
    [-1, 0, 1].into_iter().map(at).fold(0.0, f32::max).max(0.8 * at(-2)).max(0.8 * at(2))
}

/// Les meilleures coupes : là où ça change, à des distances qui font des phrases. `one` : la place du « 1 », seule permise.
fn cut(new: &[f32], first: bool, last: bool, one: Option<usize>) -> Vec<usize> {
    let n = new.len();
    if n < 32 {
        return vec![0, n];
    }
    let m = new.iter().sum::<f32>() / n as f32;
    let d = (new.iter().map(|x| (x - m).powi(2)).sum::<f32>() / n as f32).sqrt().max(0.05);
    let gain = |i: usize| (if one.is_some() { around(new, i) } else { new[i] } - m) / d - 1.1;
    let free = |i: usize| i == 0 || i == n || one.map_or(true, |p| i % 4 == p);
    let cost = |len: usize| -> f32 { match len {
        l if l % 32 == 0 => 0.0,
        l if l % 16 == 0 => 0.3,
        l if l % 8 == 0 => 0.9,
        l if l % 4 == 0 => 1.5,
        _ => 3.5,
    } };
    let mut best = vec![(f32::MIN, 0usize); n + 1];
    best[0] = (0.0, 0);
    for j in (16..=n).filter(|j| free(*j)) {
        for i in std::iter::once(0).chain(16..(j - 15).max(16)) {
            if j - i < 16 || best[i].0 == f32::MIN {
                continue;
            }
            // le début et la fin du fichier ne sont pas forcément sur une phrase
            let c = if i == 0 && first || j == n && last { 0.0 } else { cost(j - i).min(if j == n { 1.5 } else { 9.0 }) };
            let s = best[i].0 - c + if j < n { gain(j) } else { 0.0 };
            if s > best[j].0 {
                best[j] = (s, i);
            }
        }
    }
    let (mut l, mut j) = (vec![n], n);
    while j > 0 {
        j = best[j].1;
        l.push(j);
    }
    l.reverse();
    l
}

/// Un morceau entre deux coupes, comparé à ses passages les plus pleins (décibels).
#[derive(Clone, Copy)]
struct Seg {
    a: usize,
    b: usize,
    /// Le corps du morceau est là : basses et volume.
    full: bool,
    bass: f32,
    level: f32,
    kick: f32,
    rise: f32,
}

/// Des breaks sans basse d'où le corps revient d'un coup, au tempo d'un club : ses noms à lui, pas couplet et refrain.
fn club(s: &[Seg], k: &[Kind], bpm: f32) -> bool {
    let (mut n, mut longest, mut len, mut deep) = (0, 0, 0, 0.0);
    for (x, k) in s.iter().zip(k) {
        match k {
            Kind::Break | Kind::Build => {
                deep += x.bass * (x.b - x.a) as f32;
                len += x.b - x.a;
                continue;
            }
            Kind::Drop if len >= 12 && deep / (len as f32) < -8.0 => (n, longest) = (n + 1, longest.max(len)),
            _ => {}
        }
        (len, deep) = (0, 0.0);
    }
    bpm >= 118.0 && n >= 2 && longest >= 48
}

/// L'élan d'un passage : volume et basses, en décibels sous les passages pleins.
fn force(x: &Seg) -> f32 {
    0.6 * x.level + 0.4 * x.bass
}

/// Ce que les zones ne disent pas seules : les creux partiels, et les éclats avant le vrai départ.
fn hollow(s: &mut [Seg]) {
    let n = s.len();
    let len = |x: &Seg| x.b - x.a;
    // un passage plus faible entre deux plus forts
    for i in 1..n.saturating_sub(1) {
        if s[i].full && len(&s[i]) <= 64 && s[i - 1].full && s[i + 1].full && force(&s[i - 1]).min(force(&s[i + 1])) - force(&s[i]) > STEP {
            s[i].full = false;
        }
    }
    // un reste de faiblesse au bord d'un creux
    for i in (1..n).chain((0..n.saturating_sub(1)).rev()) {
        let beside = i > 0 && !s[i - 1].full || i + 1 < n && !s[i + 1].full;
        if s[i].full && beside && len(&s[i]) <= 64 && force(&s[i]) < -3.5 {
            s[i].full = false;
        }
    }
    // de courts éclats avant le premier vrai départ : encore l'intro
    let mut i = 0;
    while i < n {
        let to = (i..n).find(|j| s[*j].full != s[i].full).unwrap_or(n);
        if s[i].full {
            if to == n || s[to - 1].b - s[i].a > 24 {
                break;
            }
            s[i..to].iter_mut().for_each(|x| x.full = false);
        }
        i = to;
    }
}

fn name(s: &[Seg]) -> Vec<Kind> {
    let mut out: Vec<Kind> = s.iter().map(|x| if x.full { Kind::Groove } else { Kind::Break }).collect();
    let mut first = s.iter().position(|x| x.full).unwrap_or(0);
    let last = s.iter().rposition(|x| x.full).unwrap_or(s.len() - 1);
    let thin = |x: &Seg, next: &Seg| next.level - x.level > 2.5 || next.bass - x.bass > 3.5;
    if first > 0 && first + 1 < s.len() && s[first].b - s[first].a <= 64 && s[first + 1].full && thin(&s[first], &s[first + 1]) {
        first += 1;
    }
    out[..first].fill(Kind::Intro);
    out[last + 1..].fill(Kind::Outro);
    // la grosse caisse seule, pour mixer : le vrai début (ou la fin) est là où le reste arrive (ou part)
    if first == 0 && s.len() > 2 && s[0].b <= 200 && s[1].full && thin(&s[0], &s[1]) {
        out[0] = Kind::Intro;
    }
    if last > 1 && last + 1 == s.len() && s[last].b - s[last].a <= 200 && s[last - 1].full && thin(&s[last], &s[last - 1]) {
        out[last] = Kind::Outro;
    }
    let mut mark = 0.0;
    for i in 1..s.len() {
        if out[i] != Kind::Groove {
            continue;
        }
        let before = s[..i].iter().map(|x| x.bass * (x.b - x.a) as f32).sum::<f32>() / s[i].a.max(1) as f32;
        out[i] = match out[i - 1] {
            // le corps revient
            Kind::Break => Kind::Drop,
            // après l'intro, seulement si les basses manquaient vraiment et qu'on les a attendues
            Kind::Intro if s[i].bass - before > 8.0 && s[i].a >= 60 => Kind::Drop,
            // un drop dure tant qu'il garde son élan ; un groove qui en prend d'un coup en devient un
            Kind::Drop if force(&s[i]) > mark - STEP => Kind::Drop,
            Kind::Groove if force(&s[i]) > mark + STEP + 1.0 && s[i].b - s[i].a >= 32 => Kind::Drop,
            k => { if k == Kind::Groove { mark = mark.max(force(&s[i])); continue; } Kind::Groove }
        };
        if out[i] != out[i - 1] {
            mark = force(&s[i]);
        }
    }
    // la fin d'un break qui grimpe
    for i in 1..s.len() {
        let p = &s[i - 1];
        if out[i] == Kind::Drop && out[i - 1] == Kind::Break && p.rise > 3.0 && p.b - p.a <= if i > 1 && out[i - 2] == Kind::Break { 64 } else { 32 } {
            out[i - 1] = Kind::Build;
        }
    }
    out
}

/// Écart de force entre un groove et un drop, en décibels.
const STEP: f32 = 2.0;

#[cfg(test)]
mod tests {
    use super::*;

    const RATE: u32 = 22050;

    /// Morceau fabriqué : (mesures, grosse caisse, basse, nappe, bruit qui monte).
    fn song(bpm: f32, parts: &[(u32, bool, bool, bool, bool)], snare: bool) -> Vec<f32> {
        let beat = 60.0 / bpm;
        let mut seed = 7u32;
        let mut noise = move || {
            seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
            (seed >> 16) as f32 / 32768.0 - 1.0
        };
        let mut out = Vec::new();
        let mut beats = 0.0;
        for (bars, kick, bass, pad, climb) in parts {
            let len = *bars as f32 * 4.0;
            while out.len() as f32 / (RATE as f32) < (beats + len) * beat {
                let t = out.len() as f32 / RATE as f32;
                let b = t / beat - beats;
                let (f, half) = (b.fract() * beat, (b * 2.0).fract() * beat / 2.0);
                let tau = std::f32::consts::TAU;
                let mut s = 0.12 * noise() * (-half * 60.0).exp();
                if *kick {
                    s += 0.8 * (tau * 55.0 * f).sin() * (-f * 14.0).exp();
                }
                if snare && b as u32 % 2 == 1 {
                    s += 0.3 * noise() * (-f * 25.0).exp();
                }
                if *bass {
                    s += 0.35 * (tau * 80.0 * t).sin() * if half * bpm > 12.0 { 1.0 } else { 0.4 };
                }
                if *pad {
                    s += 0.1 * ((tau * 440.0 * t).sin() + (tau * 660.0 * t).sin());
                }
                if *climb {
                    s += 0.25 * noise() * (b / len).powi(2);
                }
                out.push(s);
            }
            beats += len;
        }
        out
    }

    fn found(s: &[f32]) -> Option<Shape> {
        let mut e = Ear::new(1, RATE);
        s.iter().for_each(|x| e.hear(*x));
        e.shape()
    }

    #[test]
    fn a_loud_offbeat_bass_does_not_move_the_grid() {
        let (bpm, tau) = (180.0f32, std::f32::consts::TAU);
        let beat = 60.0 / bpm;
        let mut out = Vec::new();
        for i in 0..(RATE as f32 * beat * 384.0) as usize {
            let t = i as f32 / RATE as f32;
            let (n, f) = ((t / beat) as u32, (t / beat).fract() * beat);
            // comme dans un vrai hardtek : la grosse caisse part de 450 Hz, plonge, tient un dixième de seconde et s'éteint ; après un silence,
            // la basse entre d'un coup entre deux coups et tient jusqu'au suivant. Sa hausse, partie de rien, pèse plus lourd.
            let dive = tau * (50.0 * f + 400.0 / 45.0 * (1.0 - (-45.0 * f).exp()));
            let body = !(128..192).contains(&n);
            let mut s = if body { 0.8 * dive.sin() * (-(f / 0.1).powi(4)).exp() } else { 0.05 * (tau * 440.0 * t).sin() };
            if body && f > beat / 2.0 {
                s += 0.3 * (tau * 90.0 * t).sin();
            }
            out.push(s);
        }
        let r = found(&out).unwrap();
        let secs = out.len() as f32 / RATE as f32;
        for s in &r.list[1..] {
            let off = (s.from * secs / beat).rem_euclid(1.0);
            assert!(off.min(1.0 - off) < 0.12, "{off} {r:?}");
        }
        assert!(r.list.len() >= 3, "{r:?}");
    }

    /// Un morceau de club dont les changements débordent de la mesure : la basse entre un temps avant le « 1 » (une levée),
    /// et le dernier coup avant un break tombe sur son « 1 ». Seuls l'accent du « 1 » et la cymbale des débuts de phrase disent où il est.
    fn spill(bpm: f32, lead: u32) -> (Vec<f32>, Vec<u32>) {
        let (beat, tau) = (60.0 / bpm, std::f32::consts::TAU);
        let mut seed = 3u32;
        // (mesures, batterie et basse)
        let parts = [(16u32, false), (32, true), (16, false), (32, true), (16, false), (16, true)];
        let starts: Vec<u32> = parts.iter().scan(lead, |at, p| { *at += p.0 * 4; Some(*at - p.0 * 4) }).collect();
        let total = lead + parts.iter().map(|p| p.0 * 4).sum::<u32>();
        let full = |n: i64| n >= 0 && parts.iter().zip(&starts).any(|(p, a)| p.1 && (*a as i64..(*a + p.0 * 4) as i64).contains(&n));
        let mut out = Vec::new();
        for i in 0..(RATE as f32 * beat * total as f32) as usize {
            let t = i as f32 / RATE as f32;
            let (n, f) = ((t / beat) as i64, (t / beat).fract() * beat);
            seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
            let hiss = (seed >> 16) as f32 / 32768.0 - 1.0;
            let bar = (n - lead as i64).rem_euclid(4);
            // la levée, et le coup qui reste au début du break
            let on = full(n) || full(n + 1) || full(n - 1);
            let mut s = 0.05 * (tau * 440.0 * t).sin() + 0.06 * hiss * (-((t / beat * 2.0).fract() * beat / 2.0) * 60.0).exp();
            if on {
                s += if bar == 0 { 0.8 } else { 0.55 } * (tau * 55.0 * f).sin() * (-f * 14.0).exp() + 0.25 * (tau * 80.0 * t).sin();
            }
            if full(n) && (n - lead as i64).rem_euclid(32) == 0 {
                s += 0.3 * hiss * (-f * 8.0).exp();
            }
            out.push(s);
        }
        (out, starts)
    }

    #[test]
    fn sections_start_on_the_one_even_when_the_change_spills_over() {
        for (bpm, lead) in [(140.0, 2), (174.0, 3), (128.0, 1)] {
            let (s, starts) = spill(bpm, lead);
            let r = found(&s).unwrap();
            let beats = s.len() as f32 / RATE as f32 / (60.0 / bpm);
            assert!(r.list.len() >= 5, "{bpm} {r:?}");
            for x in &r.list[1..] {
                let at = x.from * beats;
                let near = starts.iter().map(|b| (at - *b as f32).abs()).fold(f32::MAX, f32::min);
                assert!(near < 0.3, "{bpm} : {:?} au temps {at}, pas sur un « 1 » {starts:?} : {r:?}", x.kind);
            }
        }
    }

    #[test]
    fn the_one_is_read_in_the_bar() {
        // les graves plus forts sur le « 1 », une cymbale au début de chaque phrase, un silence des graves juste avant
        let level = |i: usize, one: usize| -> [f32; BANDS] {
            let k = (i + 4 - one) % 4;
            let low = if k == 0 { 1.0 } else if k == 3 && (i / 4) % 4 == 3 { 0.05 } else { 0.6 };
            let crash = if k == 0 && ((i - one) / 4) % 8 == 0 && i >= one { 0.5 } else { 0.05 };
            [low, low, 0.2, 0.1, 0.1, crash]
        };
        for at in 0..4 {
            let power: Vec<[f32; BANDS]> = (0..256).map(|i| level(i, at)).collect();
            assert_eq!(one(&power, [0.0; 4]).0, at);
            // les coupes ne l'emportent pas sur une mesure nette
            let mut votes = [0.0; 4];
            votes[(at + 1) % 4] = 1.0;
            assert_eq!(one(&power, votes).0, at);
        }
        // une mesure qui ne dit rien : les coupes décident
        let flat = vec![[0.5; BANDS]; 256];
        assert_eq!(one(&flat, [0.1, 0.2, 0.6, 0.1]).0, 2);
    }

    #[test]
    fn cuts_only_on_the_one() {
        // le changement culmine un temps après le « 1 » (la basse traîne) : la coupe revient sur lui
        let mut new = vec![0.1f32; 160];
        for (at, v) in [(65, 3.0), (64, 1.5), (66, 1.5), (97, 2.5), (96, 1.2)] {
            new[at] = v;
        }
        assert_eq!(cut(&new, true, true, Some(0)), [0, 64, 96, 160]);
        assert_eq!(cut(&new, true, true, None), [0, 65, 97, 160]);
        // la mesure commence ailleurs : les mêmes pics n'y sont plus
        assert!(cut(&new, true, true, Some(2)).iter().all(|c| *c == 0 || *c == 160 || c % 4 == 2));
    }

    #[test]
    fn finds_the_tempo_and_the_sections() {
        for (bpm, snare) in [(128.0, false), (174.0, true), (140.0, true)] {
            let bars = [16, 32, 16, 8, 32, 16];
            let s = song(bpm, &[(16, true, false, false, false), (32, true, true, false, false), (16, false, false, true, false), (8, false, false, true, true), (32, true, true, true, false), (16, true, false, false, false)], snare);
            let r = found(&s).unwrap();
            assert!((r.bpm - bpm).abs() < 0.2, "{bpm} : {}", r.bpm);
            assert_eq!(r.list.iter().map(|s| s.kind).collect::<Vec<_>>(), [Kind::Intro, Kind::Groove, Kind::Breakdown, Kind::Build, Kind::Drop, Kind::Outro], "{bpm} {r:?}");
            let total: u32 = bars.iter().sum();
            let mut at = 0;
            for (x, n) in r.list.iter().zip(bars) {
                let gap = (x.from * total as f32 - at as f32).abs() * 4.0;
                assert!(gap < 1.2, "{bpm} {:?} : {gap} temps d'écart", x.kind);
                assert_eq!(x.bars, n);
                at += n;
            }
            let d = r.next_drop(0.1).unwrap();
            assert_eq!(d.from, r.list[4].from);
            assert_eq!(r.next_drop(d.from).unwrap().from, d.from);
            assert_eq!(r.phrases().len(), 1 + 3 + 1 + 3 + 1);
            assert_eq!(r.at(0.999).unwrap().kind, Kind::Outro);
        }
    }

    #[test]
    fn finds_every_hole_even_after_a_deeper_one() {
        // un silence, puis un break où la batterie reste, puis encore un : chacun compte, et le drop ne dure pas jusqu'au bout
        let s = song(180.0, &[(16, false, false, true, false), (32, true, true, true, false), (16, false, false, true, false), (32, true, true, true, false), (16, true, false, false, false), (32, true, true, true, false)], true);
        let r = found(&s).unwrap();
        assert!((r.bpm - 180.0).abs() < 0.3, "{}", r.bpm);
        assert_eq!(r.list.iter().map(|s| s.kind).collect::<Vec<_>>(), [Kind::Intro, Kind::Drop, Kind::Breakdown, Kind::Drop, Kind::Breakdown, Kind::Drop], "{r:?}");
        for (x, bar) in r.list.iter().zip([0.0, 16.0, 48.0, 64.0, 96.0, 112.0]) {
            assert!((x.from * 144.0 - bar).abs() * 4.0 < 1.2, "{:?} : {}", x.kind, x.from * 144.0);
        }
        // d'un seul bloc
        let r = found(&song(140.0, &[(48, true, true, true, false)], false)).unwrap();
        assert_eq!(r.list.len(), 1);
    }

    /// Une chanson : le refrain revient à l'identique, plus plein ; chaque couplet a son air.
    #[test]
    fn names_verses_and_choruses() {
        let (rate, bpm) = (RATE as f32, 120.0);
        let tau = std::f32::consts::TAU;
        let mut seed = 9u32;
        let mut s = Vec::new();
        // (mesures, air, refrain)
        for (bars, air, full) in [(8, 0u32, false), (8, 1, false), (8, 9, true), (8, 2, false), (8, 9, true), (8, 3, false), (8, 9, true), (4, 0, false)] {
            for i in 0..(bars as f32 * 2.0 * rate) as usize {
                let t = i as f32 / rate;
                let b = t * bpm / 60.0;
                let f = b.fract() * 60.0 / bpm;
                seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
                let hiss = (seed >> 16) as f32 / 32768.0 - 1.0;
                // une note par temps, tirée de l'air du passage
                let n = (b as u32 + air * 1000).wrapping_mul(2654435761) >> 16;
                let hz = 200.0 * 2f32.powf((n % 24) as f32 / 6.0);
                let voice = if air == 0 { 0.02 } else if full { 0.3 } else { 0.04 + 0.12 * ((n >> 5) % 5) as f32 / 4.0 };
                let mut x = 0.6 * (tau * 55.0 * f).sin() * (-f * 14.0).exp() + 0.2 * (tau * 80.0 * t).sin() + voice * ((tau * hz * t).sin() + 0.5 * (tau * hz * 2.0 * t).sin());
                x += hiss * if full { 0.06 } else { 0.02 } + 0.1 * hiss * (-f * 40.0).exp();
                s.push(x * 0.5);
            }
        }
        let r = found(&s).unwrap();
        let kinds: Vec<_> = r.list.iter().map(|s| s.kind).collect();
        assert!(kinds.iter().filter(|k| **k == Kind::Chorus).count() >= 2 && kinds.contains(&Kind::Verse), "{r:?}");
        // les refrains couvrent bien les vrais
        for bar in [20.0, 36.0, 52.0] {
            assert_eq!(r.at(bar / 60.0).unwrap().kind, Kind::Chorus, "mesure {bar} : {r:?}");
        }
    }

    #[test]
    fn sections_slide_to_the_phrase_most_of_them_share() {
        // pas de voix du début : le premier son tombe entre deux « 1 »
        let go = |s: &[usize], bar1| phrased(s, bar1, 1, 0.0, 1.0, 1000);
        assert_eq!(go(&[64, 128, 200], 0), [64, 128, 192], "deux mesures de trop : ramené");
        assert_eq!(go(&[64, 128, 184], 0), [64, 128, 192]);
        assert_eq!(go(&[64, 128, 204], 0), [64, 128, 204], "à trois mesures, on n'y touche pas");
        assert_eq!(go(&[66, 130, 202], 2), [66, 130, 194], "compté depuis le « 1 »");
        // à égalité, la première place parmi les huit
        assert_eq!(go(&[72, 128], 0), [64, 128]);
        // le début du fichier, sur un « 1 », départage
        assert_eq!(phrased(&[72, 128], 0, 8, 0.0, 1.0, 1000), [72, 136]);
        // et aussi quand il tombe avant le « 1 » retenu
        assert_eq!(phrased(&[74, 130], 10, 2, 0.0, 1.0, 1000), [66, 130]);
        assert_eq!(go(&[], 3), [0usize; 0]);
    }

    #[test]
    fn sliding_never_empties_nor_disorders_the_sections() {
        // une courte section de part et d'autre d'une ligne : ses deux bouts iraient au même endroit
        assert_eq!(phrased(&[64, 128, 184, 200], 0, 1, 0.0, 1.0, 1000), [64, 128, 184, 200]);
        // ni avant le début, ni après la fin
        assert_eq!(phrased(&[8, 64, 128], 0, 1, 0.0, 1.0, 1000)[0], 8);
        assert_eq!(phrased(&[64, 128, 248], 0, 1, 0.0, 1.0, 256)[2], 248);
        let mut x = 5u32;
        let mut dice = |n: u32| { x = x.wrapping_mul(1664525).wrapping_add(1013904223); (x >> 16) % n };
        for _ in 0..5000 {
            let bar1 = dice(4) as usize;
            let mut at = bar1;
            let starts: Vec<usize> = (0..dice(12)).map(|_| { at += 4 * (1 + dice(12) as usize); at }).collect();
            let count = at + 1 + dice(40) as usize;
            let out = phrased(&starts, bar1, dice(64) as usize, 0.3, 1.0, count);
            assert_eq!(out.len(), starts.len());
            assert!(out.iter().zip(&starts).all(|(a, b)| a.abs_diff(*b) <= 8 && *a > 0 && *a < count), "{starts:?} {out:?}");
            assert!(out.windows(2).all(|w| w[0] < w[1]), "{starts:?} {out:?}");
        }
    }

    #[test]
    fn packs_for_the_phone() {
        let s = |from, to, kind| Section { from, to, kind, bars: 0 };
        let a = Shape { bpm: 174.0, list: vec![s(0.0, 0.25, Kind::Intro), s(0.25, 0.9, Kind::Drop), s(0.9, 1.0, Kind::Outro)] };
        assert_eq!(a.pack(), "174.0|I0 D250 O900");
        assert_eq!(Shape::unpack(&a.pack()), Some(a));
        assert_eq!(Shape::unpack(""), None);
    }

    #[test]
    fn says_nothing_when_unsure() {
        // pas de pulsation, trop court, silence
        let mut x = 1u32;
        let hiss: Vec<f32> = (0..RATE * 90).map(|i| { x = x.wrapping_mul(1664525).wrapping_add(1013904223); ((x >> 16) as f32 / 32768.0 - 1.0) * (0.2 + 0.1 * (i as f32 / 30000.0).sin()) }).collect();
        assert_eq!(found(&hiss), None);
        assert_eq!(found(&song(128.0, &[(8, true, true, false, false)], false)), None);
        assert_eq!(found(&vec![0.0; RATE as usize * 60]), None);
    }
}
