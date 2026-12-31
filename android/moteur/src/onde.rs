//! Forme d'onde d'un morceau : le volume, et la part des basses, pour repérer les drops et les breaks.

/// Colonnes calculées ; l'affichage en regroupe selon la place.
pub const COLUMNS: usize = 1200;

/// Une colonne, de 0 à 255 : hauteur totale, hauteur des basses, hauteur des basses et des médiums. Les aigus font le reste.
pub type Bar = [u8; 3];

/// Mesure le niveau des trois bandes, 25 fois par seconde.
pub struct Maker {
    ch: usize,
    kl: f32,
    kh: f32,
    mem: Vec<[f32; 6]>,
    c: usize,
    sum: [f64; 4],
    n: usize,
    step: usize,
    steps: Vec<[f32; 4]>,
}

impl Maker {
    pub fn new(channels: u16, rate: u32) -> Self {
        let (ch, rate) = (channels.max(1) as usize, rate.max(1000));
        let filter = |hz: f32| 1.0 - (-2.0 * std::f32::consts::PI * hz / rate as f32).exp();
        // basses sous 150 Hz, aigus au-dessus de 2500 Hz, deux passes chacun
        Self { ch, kl: filter(150.0), kh: filter(2500.0), mem: vec![[0.0; 6]; ch], c: 0, sum: [0.0; 4], n: 0, step: rate as usize / 25 * ch, steps: Vec::new() }
    }

    /// `true` toutes les 40 ms.
    pub fn hear(&mut self, s: f32) -> bool {
        let m = &mut self.mem[self.c];
        self.c = (self.c + 1) % self.ch;
        m[0] += self.kl * (s - m[0]);
        m[1] += self.kl * (m[0] - m[1]);
        m[2] += self.kh * (s - m[2]);
        let high = s - m[2];
        m[3] += self.kh * (high - m[3]);
        m[4] += self.kl * (m[2] - m[4]);
        let mid = m[2] - m[4];
        m[5] += self.kl * (mid - m[5]);
        for (t, x) in self.sum.iter_mut().zip([s, m[1], mid - m[5], high - m[3]]) {
            *t += (x * x) as f64;
        }
        self.n += 1;
        if self.n == self.step {
            self.flush();
            return true;
        }
        false
    }

    fn flush(&mut self) {
        let n = self.n as f64;
        self.steps.push(self.sum.map(|x| (x / n).sqrt() as f32));
        (self.sum, self.n) = ([0.0; 4], 0);
    }

    /// Vide s'il n'y a pas de son.
    pub fn done(&mut self) -> Vec<Bar> {
        if self.n > 0 {
            self.flush();
        }
        shrink(&self.steps, COLUMNS)
    }
}

/// L'onde et les sections, au fil de l'écoute.
pub struct Listen {
    wave: Maker,
    ear: crate::sections::Ear,
}

impl Listen {
    pub fn new(channels: u16, rate: u32) -> Self {
        Self { wave: Maker::new(channels, rate), ear: crate::sections::Ear::new(channels, rate) }
    }

    /// `true` toutes les 40 ms.
    pub fn hear(&mut self, s: f32) -> bool {
        self.ear.hear(s);
        self.wave.hear(s)
    }

    /// L'onde en texte de ce qui est déjà entendu, à sa place dans un morceau de `secs` secondes ; le reste est vide.
    pub fn sofar(&self, secs: f32) -> String {
        let n = (LIGHT as f32 * self.wave.steps.len() as f32 / (secs * 25.0).max(1.0)) as usize;
        let mut l = shrink(&self.wave.steps, n.min(LIGHT));
        l.resize(LIGHT, [0; 3]);
        pack(&l)
    }

    pub fn done(&mut self) -> (Vec<Bar>, Option<crate::sections::Shape>) {
        let (w, shape) = self.done_with_grid();
        (w, shape.map(|s| s.0))
    }

    /// Comme `done`, avec la grille des sections.
    pub fn done_with_grid(&mut self) -> (Vec<Bar>, Option<(crate::sections::Shape, crate::sections::Grid)>) {
        let w = self.wave.done();
        let shape = if w.is_empty() { None } else { self.ear.shape_and_grid() };
        (w, shape)
    }
}

/// Comme `read`, avec la grille des sections.
pub fn read_with_grid(samples: impl Iterator<Item = f32>, channels: u16, rate: u32, stop: impl Fn() -> bool) -> (Vec<Bar>, Option<(crate::sections::Shape, crate::sections::Grid)>) {
    let mut l = Listen::new(channels, rate);
    for s in samples {
        if l.hear(s) && stop() {
            return Default::default();
        }
    }
    l.done_with_grid()
}

/// Vide si `stop` répond vrai ou s'il n'y a pas de son.
pub fn wave(samples: impl Iterator<Item = f32>, channels: u16, rate: u32, stop: impl Fn() -> bool) -> Vec<Bar> {
    let mut m = Maker::new(channels, rate);
    for s in samples {
        if m.hear(s) && stop() {
            return Vec::new();
        }
    }
    m.done()
}

/// Colonnes de la version légère, pour le téléphone.
pub const LIGHT: usize = 200;
const SIXTY_FOUR: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

/// L'onde en texte : les trois hauteurs de chaque colonne, un caractère chacune (64 niveaux).
pub fn pack(w: &[Bar]) -> String {
    if w.is_empty() {
        return String::new();
    }
    let mut out = String::with_capacity(LIGHT * 3);
    for c in 0..LIGHT {
        let a = c * w.len() / LIGHT;
        let part = &w[a..((c + 1) * w.len() / LIGHT).clamp(a + 1, w.len())];
        for k in 0..3 {
            let (sum, top) = part.iter().fold((0, 0), |(s, t), x| (s + x[k] as usize, t.max(x[k] as usize)));
            out.push(SIXTY_FOUR[(sum / part.len() + top) / 8] as char);
        }
    }
    out
}

/// L'inverse de `pack`.
pub fn unpack(t: &str) -> Vec<Bar> {
    let v: Vec<u8> = t.bytes().filter_map(|b| SIXTY_FOUR.iter().position(|x| *x == b)).map(|i| (i * 4 + 2) as u8).collect();
    v.chunks_exact(3).map(|c| [c[0], c[1], c[2]]).collect()
}

/// L'onde et les sections, en une seule lecture du morceau.
pub fn read(samples: impl Iterator<Item = f32>, channels: u16, rate: u32, stop: impl Fn() -> bool) -> (Vec<Bar>, Option<crate::sections::Shape>) {
    let mut l = Listen::new(channels, rate);
    for s in samples {
        if l.hear(s) && stop() {
            return Default::default();
        }
    }
    l.done()
}

fn shrink(steps: &[[f32; 4]], columns: usize) -> Vec<Bar> {
    // un seul pic isolé ne doit pas écraser tout le reste
    if steps.is_empty() {
        return Vec::new();
    }
    let mut all: Vec<f32> = steps.iter().map(|s| s[0]).collect();
    all.sort_by(f32::total_cmp);
    let top = all[(all.len() - 1) * 99 / 100];
    if top <= 0.0 {
        return Vec::new();
    }
    let len = steps.len();
    (0..columns)
        .map(|c| {
            let a = c * len / columns;
            let b = ((c + 1) * len / columns).clamp(a + 1, len);
            // les coups comptent autant que la moyenne, et l'écart entre doux et fort est creusé : sinon un titre bien mixé fait un bloc plat
            let level = |k: usize| {
                let l = steps[a..b].iter().map(|s| s[k]);
                (l.clone().sum::<f32>() / (b - a) as f32 + l.fold(0.0, f32::max)) / 2.0
            };
            let tall = (level(0) / top).clamp(0.0, 1.0).powf(1.5) * 255.0;
            // à l'oreille, médiums et aigus comptent plus que leur énergie : sans ça tout serait basse
            let (low, mid, high) = (level(1), level(2) * 1.4, level(3) * 3.0);
            let all = (low + mid + high).max(f32::MIN_POSITIVE);
            [tall as u8, (tall * low / all) as u8, (tall * (low + mid) / all) as u8]
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(hz: f32, amp: f32, secs: f32) -> Vec<f32> {
        // stéréo, 44,1 kHz
        (0..(44100.0 * secs) as usize).flat_map(|i| { let s = amp * (i as f32 / 44100.0 * hz * std::f32::consts::TAU).sin(); [s, s] }).collect()
    }

    #[test]
    fn tells_a_break_from_a_drop() {
        // aigu doux puis basse forte
        let s: Vec<f32> = tone(4000.0, 0.2, 5.0).into_iter().chain(tone(50.0, 0.8, 5.0)).collect();
        let w = wave(s.into_iter(), 2, 44100, || false);
        assert_eq!(w.len(), COLUMNS);
        let (quiet, drop) = (w[COLUMNS / 4], w[COLUMNS * 3 / 4]);
        assert!(quiet[0] < 80 && quiet[1] < 5 && quiet[2] < quiet[0] / 2, "{quiet:?}");
        assert!(drop[0] > 240 && drop[1] > 180, "{drop:?}");
    }

    #[test]
    fn packs_for_the_phone() {
        assert_eq!(pack(&[]), "");
        let t = pack(&(0..COLUMNS).map(|i| [if i < COLUMNS / 2 { 0 } else { 255 }, 0, 128]).collect::<Vec<_>>());
        assert_eq!((t.len(), &t[..4], &t[LIGHT * 3 - 4..]), (LIGHT * 3, "AAgA", "g_Ag"));
        assert_eq!((unpack(&t).len(), unpack(&t)[0], unpack(&t)[LIGHT - 1]), (LIGHT, [2, 2, 130], [254, 2, 130]));
    }

    #[test]
    fn shows_what_is_heard_so_far() {
        let mut l = Listen::new(2, 44100);
        tone(100.0, 0.5, 5.0).into_iter().for_each(|s| { l.hear(s); });
        let w = unpack(&l.sofar(20.0));
        assert_eq!(w.len(), LIGHT);
        assert!(w[LIGHT / 4 - 2][0] > 200 && w[LIGHT / 4 + 1][0] < 5);
        assert_eq!(unpack(&Listen::new(2, 44100).sofar(20.0)).len(), LIGHT);
    }

    #[test]
    fn short_silent_or_stopped() {
        assert_eq!(wave(tone(100.0, 0.5, 0.1).into_iter(), 2, 44100, || false).len(), COLUMNS);
        assert!(wave(vec![0.0; 9000].into_iter(), 2, 44100, || false).is_empty());
        assert!(wave(std::iter::empty(), 2, 44100, || false).is_empty());
        assert!(wave(tone(100.0, 0.5, 1.0).into_iter(), 2, 44100, || true).is_empty());
    }
}
