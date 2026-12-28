//! La porte d'entrée depuis Kotlin (`com.rustube.app.play.Ear`). `Ear` ne rend jamais deux fois une adresse, et n'appelle que d'un fil à la fois.

use crate::onde::Listen;
use jni_sys::{jclass, jfloat, jint, jlong, jobject, jstring, JNIEnv};

unsafe fn text(env: *mut JNIEnv, s: String) -> jstring {
    // que des lettres simples : pas besoin du codage particulier de Java
    let s = std::ffi::CString::new(s).unwrap_or_default();
    match (**env).NewStringUTF {
        Some(f) => f(env, s.as_ptr()),
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_rustube_app_play_Ear_open(_: *mut JNIEnv, _: jclass, channels: jint, rate: jint) -> jlong {
    Box::into_raw(Box::new(Listen::new(channels.clamp(1, 8) as u16, rate.max(0) as u32))) as jlong
}

/// `n` échantillons de 16 bits à partir de l'octet `at` d'un tampon direct.
#[no_mangle]
pub unsafe extern "system" fn Java_com_rustube_app_play_Ear_hear(env: *mut JNIEnv, _: jclass, ear: jlong, buf: jobject, at: jint, n: jint) {
    let (Some(address), Some(capacity)) = ((**env).GetDirectBufferAddress, (**env).GetDirectBufferCapacity) else { return };
    let p = address(env, buf) as *const u8;
    if ear == 0 || p.is_null() || at < 0 || n < 0 || at as i64 + n as i64 * 2 > capacity(env, buf) {
        return;
    }
    let ear = &mut *(ear as *mut Listen);
    let p = p.add(at as usize) as *const i16;
    for i in 0..n as usize {
        ear.hear(p.add(i).read_unaligned() as f32 / 32768.0);
    }
}

/// L'onde de ce qui est déjà entendu, sur un morceau de `secs` secondes.
#[no_mangle]
pub unsafe extern "system" fn Java_com_rustube_app_play_Ear_sofar(env: *mut JNIEnv, _: jclass, ear: jlong, secs: jfloat) -> jstring {
    text(env, if ear == 0 { String::new() } else { (*(ear as *const Listen)).sofar(secs) })
}

/// Fin du morceau : l'onde, une tabulation, les sections.
#[no_mangle]
pub unsafe extern "system" fn Java_com_rustube_app_play_Ear_done(env: *mut JNIEnv, _: jclass, ear: jlong) -> jstring {
    let (wave, parts) = if ear == 0 { Default::default() } else { (*(ear as *mut Listen)).done() };
    text(env, format!("{}\t{}", crate::onde::pack(&wave), parts.map(|p| p.pack()).unwrap_or_default()))
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_rustube_app_play_Ear_close(_: *mut JNIEnv, _: jclass, ear: jlong) {
    if ear != 0 {
        drop(Box::from_raw(ear as *mut Listen));
    }
}
