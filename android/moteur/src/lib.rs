//! Le moteur d'écoute de Rustube : l'onde d'un morceau et ses sections, en une seule lecture.
//! Le PC l'appelle directement ; le téléphone passe par `android`.

pub mod cle;
pub mod couplets;
pub mod onde;
pub mod sections;

#[cfg(any(target_os = "android", feature = "jni"))]
mod android;
