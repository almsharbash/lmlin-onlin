package com.lmline.app

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

/** On-device translation: the message text never leaves the phone. */
fun translateText(text: String, show: (String) -> Unit) {
    val failed = "تعذرت الترجمة، تأكد من الإنترنت لتنزيل اللغة أول مرة"
    val identifier = LanguageIdentification.getClient()
    identifier.identifyLanguage(text).addOnSuccessListener { tag ->
        identifier.close()
        val arabic = text.any { it in '\u0600'..'\u06FF' }
        val source = TranslateLanguage.fromLanguageTag(tag)
            ?: if (arabic) TranslateLanguage.ARABIC else TranslateLanguage.ENGLISH
        val target = if (source == TranslateLanguage.ARABIC) TranslateLanguage.ENGLISH else TranslateLanguage.ARABIC
        val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        show("جارٍ الترجمة… (أول مرة يتم تنزيل اللغة)")
        translator.downloadModelIfNeeded().addOnSuccessListener {
            translator.translate(text)
                .addOnSuccessListener { show(it) }
                .addOnFailureListener { show(failed) }
                .addOnCompleteListener { translator.close() }
        }.addOnFailureListener { show(failed); translator.close() }
    }.addOnFailureListener { identifier.close(); show(failed) }
}
