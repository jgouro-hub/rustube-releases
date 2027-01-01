//! La clé d'un morceau (sa tonalité), pour savoir quels morceaux se fondent : « 8A », sur la roue Camelot.
//! Un calcul à part de l'onde et des sections : il s'ajoute sans rien refaire de ce qui est déjà gardé.
//! On écoute quelles notes sonnent, toutes octaves confondues, et on cherche la gamme qui leur ressemble le plus.
//! Ce n'est jamais sûr : la confiance est rendue avec la clé, et une clé douteuse doit se montrer comme telle.

/// Le son est ramené autour de cette cadence : les notes utiles sont sous 2 kHz.
const RATE: f32 = 11025.0;
/// Trois quarts de seconde par fenêtre : de quoi séparer deux demi-tons dans le grave.
const SIZE: usize = 8192;
const HOP: usize = SIZE / 2;
/// Les notes écoutées, en hertz.
const LOW: f32 = 60.0;
const HIGH: f32 = 2000.0;
/// Trois cases par demi-ton : pour retrouver l'accord du morceau, rarement pile sur 440 Hz.
const FINE: usize = 3;

/// Le poids de chaque note de la gamme à partir de la tonique, en majeur puis en mineur.
/// Appris sur 400 extraits de musique électronique dont la clé a été notée à la main (GiantSteps MTG, notes sûres seulement),
/// avec cette même écoute. La justesse se mesure sur un autre jeu, jamais sur ceux-là.
const MAJOR: [f32; 12] = [1.646, -0.508, 0.195, -0.721, 0.414, -0.128, -0.620, 1.057, -0.714, 0.010, -0.532, -0.100];
const MINOR: [f32; 12] = [1.759, -0.461, -0.046, 0.027, -0.308, -0.129, -0.574, 1.001, -0.484, -0.572, 0.087, -0.301];

/// Une clé, et ce qu'elle vaut.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Key {
    /// 0 : do, 1 : do dièse… 11 : si.
    pub tonic: u8,
    pub minor: bool,
    /// De 0 à 1 : l'avance de cette clé sur la meilleure des autres. En dessous de `SURE`, elle est douteuse.
    pub trust: f32,
}

/// L'avance à partir de laquelle la clé se montre. Choisie sur les extraits d'apprentissage seulement : au-dessus, environ
/// sept clés sur dix y sont justes et une sur dix fausse, mais un morceau sur douze seulement passe ce seuil ; les autres ne montrent
/// qu'un « ? ». Même montrée, elle reste une estimation.
pub const SURE: f32 = 0.20;

// en toutes lettres : la police de l'application n'a ni dièse ni bémol
const NAMES: [&str; 12] = ["Do", "Do dièse", "Ré", "Mi bémol", "Mi", "Fa", "Fa dièse", "Sol", "La bémol", "La", "Si bémol", "Si"];

impl Key {
    /// Sa case sur la roue Camelot : le numéro (1 à 12) et la lettre, A en mineur, B en majeur.
    pub fn wheel(&self) -> (u8, char) {
        // les numéros montent par quintes : do majeur est 8B, la mineur 8A
        let t = if self.minor { (self.tonic + 3) % 12 } else { self.tonic };
        ((t as u32 * 7 + 7) as u8 % 12 + 1, if self.minor { 'A' } else { 'B' })
    }

    /// « 8A ».
    pub fn camelot(&self) -> String {
        let (n, l) = self.wheel();
        format!("{n}{l}")
    }

    /// « La mineur ».
    pub fn name(&self) -> String {
        format!("{} {}", NAMES[self.tonic as usize % 12], if self.minor { "mineur" } else { "majeur" })
    }

    pub fn sure(&self) -> bool {
        self.trust >= SURE
    }

    /// « 8A:0.31 » : pour la garder.
    pub fn pack(&self) -> String {
        format!("{}:{:.2}", self.camelot(), self.trust)
    }

    pub fn unpack(t: &str) -> Option<Self> {
        let (c, trust) = t.split_once(':')?;
        let (n, l) = c.split_at(c.len().checked_sub(1)?);
        let n: u8 = n.parse().ok().filter(|n| (1..=12).contains(n))?;
        let minor = match l {
            "A" => true,
            "B" => false,
            _ => return None,
        };
        // l'inverse de `wheel` : 7 est son propre inverse modulo 12
        let t = ((n as u32 + 4) * 7 % 12) as u8;
        Some(Self { tonic: if minor { (t + 9) % 12 } else { t }, minor, trust: trust.parse().ok()? })
    }
}

/// Comment deux clés vont ensemble.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Fit {
    Same,
    /// Voisines sur la roue : un cran de côté, ou la même case en majeur et mineur.
    Near,
    Far,
}

/// De combien de crans les deux clés sont écartées sur la roue (0 à 6), et si elles sont du même mode.
pub fn fit(a: &Key, b: &Key) -> Fit {
    let ((na, la), (nb, lb)) = (a.wheel(), b.wheel());
    let d = (na as i32 - nb as i32).rem_euclid(12).min((nb as i32 - na as i32).rem_euclid(12));
    match (d, la == lb) {
        (0, true) => Fit::Same,
        (0, false) | (1, true) => Fit::Near,
        _ => Fit::Far,
    }
}

/// Transformée de Fourier sur place, taille puissance de deux.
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
        let a = -2.0 * std::f32::consts::PI / len as f32;
        let (wr, wi) = (a.cos(), a.sin());
        for s in (0..n).step_by(len) {
            let (mut cr, mut ci) = (1.0f32, 0.0f32);
            for k in 0..len / 2 {
                let (x, y) = (s + k, s + k + len / 2);
                let (tr, ti) = (re[y] * cr - im[y] * ci, re[y] * ci + im[y] * cr);
                (re[y], im[y]) = (re[x] - tr, im[x] - ti);
                (re[x], im[x]) = (re[x] + tr, im[x] + ti);
                (cr, ci) = (cr * wr - ci * wi, cr * wi + ci * wr);
            }
        }
        len <<= 1;
    }
}

/// Écoute un morceau et en rend la clé.
pub struct Tone {
    ch: usize,
    /// Combien d'échantillons d'origine pour un gardé.
    step: f32,
    acc: f32,
    sum: f32,
    n: f32,
    c: usize,
    mono: f32,
    /// Passe-bas avant de ralentir la cadence, deux étages.
    low: [f32; 2],
    k: f32,
    buf: Vec<f32>,
    window: Vec<f32>,
    /// La case de chaque raie du spectre, et son poids.
    bins: Vec<(usize, usize)>,
    /// Ce que chaque case a reçu, toutes octaves confondues.
    notes: [f64; 12 * FINE],
    frames: usize,
}

impl Tone {
    pub fn new(channels: u16, rate: u32) -> Self {
        let rate = rate.max(8000) as f32;
        let hz = RATE / SIZE as f32;
        let bins = (0..SIZE / 2)
            .filter(|i| (LOW..HIGH).contains(&(*i as f32 * hz)))
            .map(|i| {
                // la 440 est à la case du la, au milieu de ses trois cases
                let semis = 12.0 * (i as f32 * hz / 440.0).log2() + 9.0;
                (i, ((semis * FINE as f32).round() as i64).rem_euclid(12 * FINE as i64) as usize)
            })
            .collect();
        let window = (0..SIZE).map(|i| 0.5 - 0.5 * (2.0 * std::f32::consts::PI * i as f32 / SIZE as f32).cos()).collect();
        Self { ch: channels.max(1) as usize, step: rate / RATE, acc: 0.0, sum: 0.0, n: 0.0, c: 0, mono: 0.0, low: [0.0; 2], k: 1.0 - (-2.0 * std::f32::consts::PI * 2500.0 / rate).exp(), buf: Vec::with_capacity(SIZE), window, bins, notes: [0.0; 12 * FINE], frames: 0 }
    }

    /// Un échantillon, canaux entrelacés.
    pub fn hear(&mut self, s: f32) {
        self.mono += s;
        self.c += 1;
        if self.c < self.ch {
            return;
        }
        let x = self.mono / self.ch as f32;
        (self.mono, self.c) = (0.0, 0);
        self.low[0] += self.k * (x - self.low[0]);
        self.low[1] += self.k * (self.low[0] - self.low[1]);
        self.sum += self.low[1];
        self.n += 1.0;
        self.acc += 1.0;
        if self.acc < self.step {
            return;
        }
        self.acc -= self.step;
        self.buf.push(self.sum / self.n);
        (self.sum, self.n) = (0.0, 0.0);
        if self.buf.len() == SIZE {
            self.frame();
            self.buf.drain(..HOP);
        }
    }

    fn frame(&mut self) {
        let mut re: Vec<f32> = self.buf.iter().zip(&self.window).map(|(x, w)| x * w).collect();
        let mut im = vec![0.0f32; SIZE];
        fft(&mut re, &mut im);
        let mag: Vec<f32> = (0..SIZE / 2).map(|i| (re[i] * re[i] + im[i] * im[i]).sqrt()).collect();
        let mut now = [0.0f32; 12 * FINE];
        for &(i, note) in &self.bins {
            // seulement les sommets : une note, pas le souffle autour ; les graves pèsent moins, la grosse caisse y règne
            if mag[i] > mag[i - 1] && mag[i] >= mag[i + 1] {
                let hz = i as f32 * RATE / SIZE as f32;
                now[note] += mag[i] * mag[i] * (hz / 200.0).min(1.0);
            }
        }
        let top = now.iter().cloned().fold(0.0f32, f32::max);
        if top > 1e-9 {
            // chaque fenêtre compte autant, forte ou douce : un break en dit autant qu'un drop
            for (a, b) in self.notes.iter_mut().zip(now) {
                *a += (b / top).sqrt() as f64;
            }
            self.frames += 1;
        }
    }

    /// Les douze notes, accord du morceau retrouvé. `None` : trop court ou muet.
    pub fn notes(&self) -> Option<[f32; 12]> {
        if self.frames < 8 {
            return None;
        }
        // le décalage (en tiers de demi-ton) qui rassemble le mieux l'énergie sur douze cases
        let shift = (0..FINE).max_by(|a, b| {
            let on = |s: usize| (0..12).map(|n| self.notes[(n * FINE + s) % (12 * FINE)]).sum::<f64>();
            on(*a).total_cmp(&on(*b))
        })?;
        let n = 12 * FINE;
        let mut c = [0.0f32; 12];
        for (i, x) in c.iter_mut().enumerate() {
            let at = i * FINE + shift;
            *x = (self.notes[at % n] + 0.5 * (self.notes[(at + 1) % n] + self.notes[(at + n - 1) % n])) as f32;
        }
        // un accord trouvé une case trop haut appartient au demi-ton du dessus
        if shift == FINE - 1 {
            c.rotate_right(1);
        }
        Some(c)
    }

    /// La clé, et son avance sur les autres. `None` : rien à entendre.
    pub fn key(&self) -> Option<Key> {
        let c = self.notes()?;
        let like = |p: &[f32; 12], tonic: usize| {
            let (mc, mp) = (c.iter().sum::<f32>() / 12.0, p.iter().sum::<f32>() / 12.0);
            let (mut xy, mut xx, mut yy) = (0.0, 0.0, 0.0);
            for i in 0..12 {
                let (x, y) = (c[(i + tonic) % 12] - mc, p[i] - mp);
                xy += x * y;
                xx += x * x;
                yy += y * y;
            }
            if xx > 0.0 && yy > 0.0 { xy / (xx * yy).sqrt() } else { 0.0 }
        };
        let mut all: Vec<(f32, u8, bool)> = (0..12).flat_map(|t| [(like(&MAJOR, t), t as u8, false), (like(&MINOR, t), t as u8, true)]).collect();
        all.sort_by(|a, b| b.0.total_cmp(&a.0));
        let (best, next) = (all[0], all[1]);
        (best.0 > 0.0).then_some(Key { tonic: best.1, minor: best.2, trust: (best.0 - next.0).clamp(0.0, 1.0) })
    }
}

/// La clé d'un morceau lu d'un bout à l'autre. `None` si `stop` répond vrai, ou s'il n'y a rien à entendre.
pub fn read(samples: impl Iterator<Item = f32>, channels: u16, rate: u32, stop: impl Fn() -> bool) -> Option<Key> {
    let mut t = Tone::new(channels, rate);
    for (i, s) in samples.enumerate() {
        t.hear(s);
        if i % 65536 == 0 && stop() {
            return None;
        }
    }
    t.key()
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Des accords joués en sinus, à 44,1 kHz : `notes` en demi-tons depuis le do.
    fn play(chords: &[&[i32]], tune: f32) -> Option<Key> {
        let rate = 44100;
        let mut t = Tone::new(2, rate);
        for (k, chord) in chords.iter().cycle().take(chords.len() * 6).enumerate() {
            for i in 0..rate * 2 {
                let x = (k * rate as usize * 2 + i as usize) as f32 / rate as f32;
                let s: f32 = chord.iter().map(|n| (2.0 * std::f32::consts::PI * 261.626 * tune * 2f32.powf(*n as f32 / 12.0) * x).sin()).sum::<f32>() * 0.2;
                t.hear(s);
                t.hear(s);
            }
        }
        t.key()
    }

    #[test]
    fn a_scale_played_plainly_is_heard() {
        // do majeur : do, fa, sol, do ; la mineur : la, ré, mi, la
        let c = play(&[&[0, 4, 7], &[5, 9, 12], &[7, 11, 14], &[0, 4, 7]], 1.0).unwrap();
        assert_eq!((c.tonic, c.minor, c.camelot()), (0, false, "8B".to_string()));
        let a = play(&[&[9, 12, 16], &[2, 5, 9], &[4, 7, 11], &[9, 12, 16]], 1.0).unwrap();
        assert_eq!((a.tonic, a.minor, a.camelot(), a.name()), (9, true, "8A".to_string(), "La mineur".to_string()));
        // un morceau accordé un tiers de demi-ton trop haut reste dans sa clé
        let high = play(&[&[9, 12, 16], &[2, 5, 9], &[4, 7, 11], &[9, 12, 16]], 2f32.powf(0.3 / 12.0)).unwrap();
        assert_eq!((high.tonic, high.minor), (9, true));
        // fa dièse mineur
        let f = play(&[&[6, 9, 13], &[11, 14, 18], &[1, 4, 8], &[6, 9, 13]], 1.0).unwrap();
        assert_eq!((f.tonic, f.minor, f.camelot()), (6, true, "11A".to_string()));
    }

    #[test]
    fn silence_and_noise_never_give_a_sure_key() {
        let mut t = Tone::new(2, 44100);
        (0..44100 * 20).for_each(|_| t.hear(0.0));
        assert_eq!(t.key(), None);
        assert_eq!(Tone::new(1, 0).key(), None);
        // du bruit : une clé peut sortir, jamais sûre
        let mut t = Tone::new(1, 44100);
        let mut x = 12345u32;
        for _ in 0..44100 * 30 {
            x = x.wrapping_mul(1664525).wrapping_add(1013904223);
            t.hear((x >> 8) as f32 / 8388608.0 - 1.0);
        }
        assert!(t.key().is_none_or(|k| !k.sure()), "{:?}", t.key());
    }

    #[test]
    fn the_wheel_knows_its_neighbours() {
        let k = |tonic, minor| Key { tonic, minor, trust: 1.0 };
        // les 24 cases, toutes différentes, et relues telles quelles
        let mut seen: Vec<String> = (0..12).flat_map(|t| [k(t, false), k(t, true)]).map(|x| {
            assert_eq!(Key::unpack(&x.pack()).map(|y| (y.tonic, y.minor)), Some((x.tonic, x.minor)), "{}", x.pack());
            x.camelot()
        }).collect();
        seen.sort();
        seen.dedup();
        assert_eq!(seen.len(), 24);
        assert_eq!((k(9, true).camelot(), k(0, false).camelot(), k(4, true).camelot(), k(5, true).camelot(), k(11, false).camelot()), ("8A".into(), "8B".into(), "9A".into(), "4A".into(), "1B".into()));
        // la mineur : avec lui-même, son relatif do majeur, ses voisins mi mineur et ré mineur ; pas avec si mineur
        assert_eq!(fit(&k(9, true), &k(9, true)), Fit::Same);
        assert_eq!((fit(&k(9, true), &k(0, false)), fit(&k(9, true), &k(4, true)), fit(&k(9, true), &k(2, true))), (Fit::Near, Fit::Near, Fit::Near));
        assert_eq!((fit(&k(9, true), &k(11, true)), fit(&k(9, true), &k(7, false)), fit(&k(0, true), &k(5, true))), (Fit::Far, Fit::Far, Fit::Near));
        // 12 et 1 sont voisins : la roue tourne
        assert_eq!(fit(&k(4, false), &k(11, false)), Fit::Near);
        assert_eq!((Key::unpack("13A:0.5"), Key::unpack("8C:0.5"), Key::unpack("")), (None, None, None));
    }
}
