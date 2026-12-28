//! Couplets et refrains : un refrain revient presque à l'identique, avec plus de voix et d'aigus ; un couplet moins.
//! Une formule fixe, mesure par mesure. Ses poids ont été réglés sur 912 morceaux découpés à la main (Harmonix Set, licence MIT).

const FFT: usize = 2048;
const HOP: usize = 1024;
const MELS: usize = 80;
/// Bandes fines, pour reconnaître un passage qui revient.
const FINE: usize = 20;
/// Coupures des bandes larges, en hertz.
const CUTS: [f32; 5] = [60.0, 150.0, 500.0, 2000.0, 6000.0];
const TRAITS: usize = 32;

/// Poids de chaque trait pour : couplet, refrain, autre.
const W: [[f32; 32]; 3] = [
    [-3.8108, 2.2259, -1.1468, -1.1356, 0.4828, 1.2886, -0.0220, -0.1259, -0.0129, 0.0341, -0.0140, 0.0084, -0.0027, -0.0305, 0.0623, 0.0217, -0.0064, 0.0073, -0.0160, 0.0167, 0.0004, 0.0594, -0.0321, 0.1044, -0.1153, 0.0271, -2.0044, 0.0043, 0.0115, 0.1095, -1.0121, -0.1401],
    [2.4884, 0.0308, 2.5218, 0.6972, -0.2107, -1.0206, 0.0276, 0.1382, 0.0231, -0.0167, 0.0170, 0.0021, 0.0138, 0.0151, -0.0432, 0.0041, 0.0006, -0.0038, 0.0033, -0.0020, 0.0022, -0.0056, -0.0236, -0.0429, 0.0718, -0.0456, -0.2487, 0.0086, -0.0234, -3.1873, 0.7657, 0.1592],
    [1.3224, -2.2567, -1.3750, 0.4384, -0.2721, -0.2680, -0.0057, -0.0122, -0.0103, -0.0174, -0.0030, -0.0105, -0.0112, 0.0155, -0.0190, -0.0258, 0.0057, -0.0035, 0.0127, -0.0147, -0.0026, -0.0538, 0.0557, -0.0614, 0.0435, 0.0185, 2.2531, -0.0128, 0.0119, 3.0778, 0.2464, -0.0191],
];
const BIAS: [f32; 3] = [2.1741, -0.4619, -1.7122];
/// Ce que coûte un changement de nom d'une mesure à l'autre.
const TURN: f32 = 2.0;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Part {
    Verse,
    Chorus,
    Other,
}

/// Le spectre du morceau, une image toutes les 46 ms.
pub struct Mel {
    half: bool,
    kept: Option<f32>,
    rate: f32,
    buf: Vec<f32>,
    frames: Vec<([f32; FINE], [f32; 6])>,
    window: Vec<f32>,
    /// Pour chaque bande : première case, et le poids de chacune.
    bank: Vec<(usize, Vec<f32>, usize)>,
    max: usize,
}

impl Mel {
    pub fn new(rate: f32, secs: f32) -> Self {
        let half = rate > 30000.0;
        let rate = if half { rate / 2.0 } else { rate };
        let mel = |f: f32| if f < 1000.0 { f * 3.0 / 200.0 } else { 15.0 + (f / 1000.0).ln() / (6.4f32.ln() / 27.0) };
        let hz = |m: f32| if m < 15.0 { m * 200.0 / 3.0 } else { 1000.0 * ((m - 15.0) * 6.4f32.ln() / 27.0).exp() };
        let top = mel(11025f32.min(rate / 2.0));
        let edge: Vec<f32> = (0..MELS + 2).map(|i| hz(top * i as f32 / (MELS + 1) as f32)).collect();
        let bin = rate / FFT as f32;
        let bank = (0..MELS)
            .map(|m| {
                let (a, b, c) = (edge[m], edge[m + 1], edge[m + 2]);
                let from = (a / bin).ceil() as usize;
                let w = (from..=FFT / 2).map(|k| k as f32 * bin).take_while(|f| *f < c).map(|f| ((f - a) / (b - a)).min((c - f) / (c - b)).max(0.0)).collect();
                (from, w, CUTS.iter().filter(|x| b >= **x).count())
            })
            .collect();
        let window = (0..FFT).map(|i| 0.5 - 0.5 * (std::f32::consts::TAU * i as f32 / FFT as f32).cos()).collect();
        // la première image est centrée sur le début
        Self { half, kept: None, rate, buf: vec![0.0; FFT / 2], frames: Vec::new(), window, bank, max: (secs * rate) as usize / HOP }
    }

    pub fn hear(&mut self, x: f32) {
        let x = match self.kept.take() {
            _ if !self.half => x,
            Some(y) => (x + y) / 2.0,
            None => return self.kept = Some(x),
        };
        self.buf.push(x);
        if self.buf.len() < FFT {
            return;
        }
        if self.frames.len() < self.max {
            let mut re: Vec<f32> = self.buf.iter().zip(&self.window).map(|(a, b)| a * b).collect();
            let mut im = vec![0.0; FFT];
            fft(&mut re, &mut im);
            let (mut fine, mut wide) = ([0.0; FINE], [0.0; 6]);
            for (m, (from, w, band)) in self.bank.iter().enumerate() {
                let e: f32 = w.iter().enumerate().map(|(k, w)| w * (re[from + k] * re[from + k] + im[from + k] * im[from + k])).sum();
                fine[m * FINE / MELS] += e;
                wide[*band] += e;
            }
            self.frames.push((fine, wide));
        }
        self.buf.drain(..HOP);
    }

    /// Le nom de chaque mesure. `beats` : début de chaque temps, en secondes, à partir d'une première mesure.
    pub fn parts(&self, beats: &[f32]) -> Option<Song> {
        let at = |t: f32| ((t * self.rate / HOP as f32).round() as usize).min(self.frames.len().saturating_sub(1));
        let (mut fine, mut wide) = (Vec::new(), Vec::new());
        for w in beats.windows(2) {
            let (a, b) = (at(w[0]), at(w[1]).max(at(w[0]) + 1));
            let l = &self.frames.get(a..b)?;
            let n = l.len() as f32;
            fine.push(std::array::from_fn(|k| l.iter().map(|f| f.0[k]).sum::<f32>() / n));
            wide.push(std::array::from_fn(|k| l.iter().map(|f| f.1[k]).sum::<f32>() / n));
        }
        let x = traits(&fine, &wide)?;
        let odds: Vec<[f32; 3]> = x
            .iter()
            .map(|f| {
                let z: [f32; 3] = std::array::from_fn(|k| BIAS[k] + W[k].iter().zip(f).map(|(a, b)| a * b).sum::<f32>());
                let top = z.iter().cloned().fold(f32::MIN, f32::max);
                let s = z.iter().map(|v| (v - top).exp()).sum::<f32>().ln();
                z.map(|v| v - top - s)
            })
            .collect();
        Some(Song { parts: smooth(&odds), odds, traits: x })
    }
}

/// Blocs de mesures du même nom : (nom, de, à).
pub fn blocks(parts: &[Part]) -> Vec<(Part, usize, usize)> {
    let mut out: Vec<(Part, usize, usize)> = Vec::new();
    for (i, p) in parts.iter().enumerate() {
        match out.last_mut() {
            Some(b) if b.0 == *p => b.2 = i + 1,
            _ => out.push((*p, i, i + 1)),
        }
    }
    out
}

impl Song {
    /// Dans une chanson, certaines mesures reviennent partout et d'autres presque jamais ; un riddim de dub se répète d'un bout à l'autre.
    fn uneven(&self) -> f32 {
        let n = self.traits.len() as f32;
        let m = self.traits.iter().map(|t| t[5]).sum::<f32>() / n;
        (self.traits.iter().map(|t| (t[5] - m).powi(2)).sum::<f32>() / n).sqrt()
    }

    /// Est-ce une chanson ? Ses refrains reviennent et ses blocs restent courts ; un morceau de club tourne des minutes entières.
    pub fn sung(&self, bar: f32) -> bool {
        let b = blocks(&self.parts);
        let n = |p: Part| b.iter().filter(|x| x.0 == p).count();
        let long = b.iter().filter(|x| x.0 != Part::Other).map(|x| x.2 - x.1).max().unwrap_or(0);
        n(Part::Chorus) >= 2 && n(Part::Verse) >= 1 && long as f32 * bar <= 60.0 && self.traits[0][29] <= 0.88 && self.uneven() >= 0.24
    }
}

pub struct Song {
    pub parts: Vec<Part>,
    /// Vraisemblance (logarithme) de chaque nom, par mesure.
    pub odds: Vec<[f32; 3]>,
    pub traits: Vec<[f32; TRAITS]>,
}

/// Transformée de Fourier rapide, sur place.
fn fft(re: &mut [f32], im: &mut [f32]) {
    let n = re.len();
    let mut j = 0;
    for i in 1..n {
        let mut bit = n >> 1;
        while j & bit != 0 {
            j ^= bit;
            bit >>= 1;
        }
        j |= bit;
        if i < j {
            re.swap(i, j);
            im.swap(i, j);
        }
    }
    let mut len = 2;
    while len <= n {
        let half = len / 2;
        let turn: Vec<(f32, f32)> = (0..half).map(|k| { let (s, c) = (-std::f32::consts::TAU * k as f32 / len as f32).sin_cos(); (c, s) }).collect();
        for s in (0..n).step_by(len) {
            for (k, (c, d)) in turn.iter().enumerate() {
                let (a, b) = (s + k, s + k + half);
                let (x, y) = (re[b] * c - im[b] * d, re[b] * d + im[b] * c);
                (re[b], im[b]) = (re[a] - x, im[a] - y);
                re[a] += x;
                im[a] += y;
            }
        }
        len *= 2;
    }
}

fn rank(v: impl Iterator<Item = f32>, p: f32) -> f32 {
    let mut s: Vec<f32> = v.collect();
    s.sort_by(f32::total_cmp);
    let x = p * (s.len() - 1) as f32;
    let i = x as usize;
    s[i] + (s[(i + 1).min(s.len() - 1)] - s[i]) * (x - i as f32)
}

/// Ce qui décrit chaque mesure : combien elle revient ailleurs, son niveau face au reste, sa place.
fn traits(fine: &[[f32; FINE]], wide: &[[f32; 6]]) -> Option<Vec<[f32; TRAITS]>> {
    let n = fine.len() / 4;
    if n < 16 {
        return None;
    }
    let all: Vec<f32> = wide.iter().map(|w| w.iter().sum()).collect();
    let top = rank(all.iter().copied(), 0.9);
    if top <= 0.0 {
        return None;
    }
    let db = |x: f32| 10.0 * (x / top + 1e-5).log10();
    // le timbre, temps par temps, chaque bande rapportée à ses variations
    let mut z: Vec<[f32; FINE]> = fine.iter().map(|f| f.map(db)).collect();
    for k in 0..FINE {
        let m = z.iter().map(|f| f[k]).sum::<f32>() / z.len() as f32;
        let d = (z.iter().map(|f| (f[k] - m).powi(2)).sum::<f32>() / z.len() as f32).sqrt().max(3.0);
        z.iter_mut().for_each(|f| f[k] = (f[k] - m) / d);
    }
    let dot: Vec<Vec<f32>> = (0..n).map(|a| (0..n).map(|b| (0..4).map(|i| z[a * 4 + i].iter().zip(&z[b * 4 + i]).map(|(x, y)| x * y).sum::<f32>()).sum()).collect()).collect();
    // pour un passage de `m` mesures : sa ressemblance avec les deux autres passages les plus proches
    let twins = |m: usize| -> Vec<[f32; 2]> {
        let force: Vec<f32> = (0..=n - m).map(|i| ((0..m).map(|k| dot[i + k][i + k]).sum::<f32>() + 1e-9).sqrt()).collect();
        (0..n)
            .map(|i| {
                let mut out = [-0.2f32; 2];
                if i > n - m {
                    return out;
                }
                let mut r: Vec<f32> = (0..=n - m).map(|j| if j.abs_diff(i) < m { -1.0 } else { (0..m).map(|k| dot[i + k][j + k]).sum::<f32>() / (force[i] * force[j]) }).collect();
                for o in &mut out {
                    let Some(b) = (0..r.len()).max_by(|a, b| r[*a].total_cmp(&r[*b])) else { break };
                    *o = r[b].max(-0.2);
                    for (j, x) in r.iter_mut().enumerate() {
                        if j.abs_diff(b) < m {
                            *x = -1.0;
                        }
                    }
                }
                out
            })
            .collect()
    };
    // une mesure vaut le meilleur des passages qui la contiennent
    let best = |t: &[[f32; 2]], m: usize, c: usize| -> Vec<f32> { (0..n).map(|i| t[(i + 1).saturating_sub(m)..=i].iter().map(|x| x[c]).fold(f32::MIN, f32::max)).collect() };
    let (four, eight) = (twins(4), twins(8));
    let (b4, b8, second) = (best(&four, 4, 0), best(&eight, 8, 0), best(&eight, 8, 1));
    let mean = |v: &[f32]| v.iter().sum::<f32>() / v.len().max(1) as f32;
    let around = |v: &[f32], i: usize| mean(&v[i.saturating_sub(2)..(i + 3).min(n)]);

    // niveaux par mesure, rapportés au milieu du morceau
    let bar = |f: &dyn Fn(usize) -> f32| -> Vec<f32> {
        let v: Vec<f32> = (0..n).map(|b| (b * 4..b * 4 + 4).map(f).sum::<f32>() / 4.0).collect();
        let m = rank(v.iter().copied(), 0.5);
        v.iter().map(|x| x - m).collect()
    };
    let levels = [bar(&|i| db(wide[i][3])), bar(&|i| (db(wide[i][3]) + db(wide[i][4]) + db(wide[i][5])) / 3.0), bar(&|i| db(wide[i][1])), bar(&|i| db(all[i]))];
    let part = |v: &[f32], a: isize, b: usize| { let a = a.max(0) as usize; let b = b.min(n); v[a.min(b)..b].iter().sum::<f32>() / b.saturating_sub(a).max(1) as f32 };
    let (whole, mid) = (mean(&b8), &levels[0]);
    Some(
        (0..n)
            .map(|i| {
                let mut f = [0.0; TRAITS];
                let s = i as isize;
                f[..6].copy_from_slice(&[b4[i], b8[i], second[i], around(&b8, i), if i > 8 { around(&b8, i - 8) } else { -0.2 }, if i + 6 < n { around(&b8, i + 8) } else { -0.2 }]);
                for (k, v) in levels.iter().enumerate() {
                    f[6 + k * 5..11 + k * 5].copy_from_slice(&[part(v, s - 1, i + 2), part(v, s - 4, i + 5), if i > 4 { part(v, s - 12, i - 3) } else { -20.0 }, if i + 4 < n { part(v, s + 4, i + 13) } else { -20.0 }, v[i] - mean(v)]);
                }
                let share = |v: &[f32]| v.iter().filter(|x| v[i] > **x).count() as f32 / n as f32;
                f[26..].copy_from_slice(&[i as f32 / n as f32, i.min(40) as f32, (n - i).min(40) as f32, whole, share(&b8), share(mid)]);
                f
            })
            .collect(),
    )
}

/// La suite de noms la plus vraisemblable, sachant qu'on n'en change pas à chaque mesure.
fn smooth(odds: &[[f32; 3]]) -> Vec<Part> {
    let mut s = odds[0];
    let mut from: Vec<[usize; 3]> = Vec::new();
    for o in &odds[1..] {
        let b: [usize; 3] = std::array::from_fn(|k| (0..3).max_by(|x, y| (s[*x] - if *x == k { 0.0 } else { TURN }).total_cmp(&(s[*y] - if *y == k { 0.0 } else { TURN }))).unwrap_or(k));
        s = std::array::from_fn(|k| s[b[k]] - if b[k] == k { 0.0 } else { TURN } + o[k]);
        from.push(b);
    }
    let mut k = (0..3).max_by(|a, b| s[*a].total_cmp(&s[*b])).unwrap_or(2);
    let mut out = vec![k];
    for b in from.iter().rev() {
        k = b[k];
        out.push(k);
    }
    out.iter().rev().map(|k| [Part::Verse, Part::Chorus, Part::Other][*k]).collect()
}
