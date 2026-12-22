// SPDX-License-Identifier: GPL-3.0-only
//! Grammar and spelling check for the keyboard, with Harper. Everything runs on the phone.

use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::Arc;

use harper_core::linting::{LintGroup, Linter, Suggestion};
use harper_core::spell::{FstDictionary, MergedDictionary, MutableDictionary};
use harper_core::{DictWordMetadata, Dialect, Document};
use jni::objects::{JClass, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;
use serde_json::json;

struct Checker {
    dictionary: Arc<MergedDictionary>,
    linter: LintGroup,
}

/// rules that are not wanted in a private keyboard: crude words are fine here
const DISABLED_RULES: &[&str] = &["AvoidCurses"];

fn dialect(code: jint) -> Dialect {
    match code {
        1 => Dialect::British,
        2 => Dialect::Canadian,
        3 => Dialect::Australian,
        4 => Dialect::Indian,
        _ => Dialect::American,
    }
}

fn new_checker(words: &str, dialect_code: jint) -> Checker {
    let mut own = MutableDictionary::new();
    for word in words.lines().map(str::trim).filter(|w| !w.is_empty()) {
        own.append_word_str(word, DictWordMetadata::default());
    }
    let mut merged = MergedDictionary::new();
    merged.add_dictionary(FstDictionary::curated());
    merged.add_dictionary(Arc::new(own));
    let dictionary = Arc::new(merged);
    let mut linter = LintGroup::new_curated(dictionary.clone(), dialect(dialect_code));
    for rule in DISABLED_RULES {
        linter.config.set_rule_enabled(*rule, false);
    }
    Checker { dictionary, linter }
}

/// the problems in [text] as JSON; positions are in UTF-16 units like Java strings
fn lint(checker: &mut Checker, text: &str) -> String {
    let document = Document::new_plain_english(text, checker.dictionary.as_ref());
    let chars: Vec<char> = text.chars().collect();
    // UTF-16 offset of every char position
    let mut utf16 = Vec::with_capacity(chars.len() + 1);
    let mut offset = 0usize;
    for c in &chars {
        utf16.push(offset);
        offset += c.len_utf16();
    }
    utf16.push(offset);
    let mut lints = checker.linter.lint(&document);
    lints.sort_by_key(|l| (l.span.start, l.priority));
    let out: Vec<_> = lints
        .iter()
        .filter(|l| l.span.end <= chars.len() && l.span.start <= l.span.end)
        .map(|l| {
            let original = l.span.get_content_string(&chars);
            let suggestions: Vec<_> = l
                .suggestions
                .iter()
                .take(5)
                .map(|s| match s {
                    Suggestion::ReplaceWith(r) => r.iter().collect::<String>(),
                    Suggestion::InsertAfter(r) => original.clone() + &r.iter().collect::<String>(),
                    Suggestion::Remove => String::new(),
                })
                .collect();
            json!({
                "start": utf16[l.span.start],
                "end": utf16[l.span.end],
                "kind": l.lint_kind.to_string(),
                "message": l.message,
                "suggestions": suggestions,
            })
        })
        .collect();
    serde_json::Value::Array(out).to_string()
}

fn string(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|s| s.into()).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_helium314_keyboard_latin_writing_Harper_nativeCreate(
    mut env: JNIEnv,
    _class: JClass,
    words: JString,
    dialect_code: jint,
) -> jlong {
    let words = string(&mut env, &words);
    match catch_unwind(|| new_checker(&words, dialect_code)) {
        Ok(checker) => Box::into_raw(Box::new(checker)) as jlong,
        Err(_) => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_helium314_keyboard_latin_writing_Harper_nativeLint(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    text: JString,
) -> jstring {
    let text = string(&mut env, &text);
    let result = if handle == 0 {
        "[]".to_string()
    } else {
        let checker = unsafe { &mut *(handle as *mut Checker) };
        catch_unwind(AssertUnwindSafe(|| lint(checker, &text))).unwrap_or_else(|_| "[]".to_string())
    };
    env.new_string(result).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_helium314_keyboard_latin_writing_Harper_nativeDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        drop(unsafe { Box::from_raw(handle as *mut Checker) });
    }
}
