//! TinyASR for the browser: the crate's C API plus buffers that JavaScript can fill.
//! After web/wasm/src/lib.rs of https://github.com/dkaraush/tinyasr (Apache License 2.0), without its threads.
#![allow(unsafe_code)]

pub use tinyasr;

/// n bytes, 16-byte aligned (f32 audio and model files fit).
#[unsafe(no_mangle)]
pub extern "C" fn tinyasr_alloc(n: usize) -> *mut u8 {
    let layout = core::alloc::Layout::from_size_align(n.max(1), 16).unwrap();
    // SAFETY: the layout has a nonzero size.
    unsafe { std::alloc::alloc(layout) }
}

/// # Safety: p came from tinyasr_alloc(n).
#[unsafe(no_mangle)]
pub unsafe extern "C" fn tinyasr_dealloc(p: *mut u8, n: usize) {
    let layout = core::alloc::Layout::from_size_align(n.max(1), 16).unwrap();
    unsafe { std::alloc::dealloc(p, layout) }
}

#[link(wasm_import_module = "env")]
unsafe extern "C" {
    /// performance.now() in seconds, given by the page.
    fn now() -> f64;
}

extern "C" fn clock() -> f64 {
    // SAFETY: a plain JavaScript function without arguments.
    unsafe { now() }
}

/// The clock to pass to tinyasr_session_new (a function pointer: its table index in wasm).
#[unsafe(no_mangle)]
pub extern "C" fn tinyasr_clock() -> extern "C" fn() -> f64 {
    clock
}
