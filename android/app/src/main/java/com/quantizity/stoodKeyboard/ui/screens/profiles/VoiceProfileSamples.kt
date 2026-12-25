package com.quantizity.stoodKeyboard.ui.screens.profiles

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage

/**
 * Frases guía de lectura (duración recomendada 5–15 s) y frases de prueba rápida por idioma.
 */
object VoiceProfileSamples {
    fun recordingGuideFor(language: SupportedLanguage): String = when (language) {
        SupportedLanguage.ES ->
            "Hola, estoy grabando mi voz para crear un perfil local. Me gusta hablar de forma clara y tranquila."
        SupportedLanguage.EN ->
            "Hello, I am recording my voice to create a local profile. I like speaking clearly and at a steady pace."
        SupportedLanguage.FR ->
            "Bonjour, j'enregistre ma voix pour créer un profil local. Je parle calmement et clairement."
        SupportedLanguage.DE ->
            "Hallo, ich nehme meine Stimme für ein lokales Profil auf. Ich spreche ruhig und deutlich."
        SupportedLanguage.PT ->
            "Olá, estou a gravar a minha voz para criar um perfil local. Falo de forma clara e tranquila."
        SupportedLanguage.IT ->
            "Ciao, sto registrando la mia voce per creare un profilo locale. Parlo in modo chiaro e naturale."
        SupportedLanguage.ZH ->
            "你好，我正在录制我的声音以创建本地语音配置文件。我说话清晰自然。"
        SupportedLanguage.JA ->
            "こんにちは、ローカルの音声プロフィールを作成するために声を録音しています。はっきり自然に話します。"
        SupportedLanguage.KO ->
            "안녕하세요, 로컬 음성 프로필을 만들기 위해 제 목소리를 녹음하고 있습니다. 또렷하고 자연스럽게 말합니다."
    }

    fun quickTestPhraseFor(language: SupportedLanguage): String = when (language) {
        SupportedLanguage.ES -> "Hola, esta es una prueba rápida con mi voz clonada en español."
        SupportedLanguage.EN -> "Hello, this is a quick test using my cloned voice in English."
        SupportedLanguage.FR -> "Bonjour, ceci est un test rapide avec ma voix clonée en français."
        SupportedLanguage.DE -> "Hallo, dies ist ein kurzer Test mit meiner geklonten Stimme auf Deutsch."
        SupportedLanguage.PT -> "Olá, este é um teste rápido com a minha voz clonada em português."
        SupportedLanguage.IT -> "Ciao, questo è un test rapido con la mia voce clonata in italiano."
        SupportedLanguage.ZH -> "你好，这是使用我克隆声音进行的中文快速测试。"
        SupportedLanguage.JA -> "こんにちは、これはクローンした声を使った日本語のテストです。"
        SupportedLanguage.KO -> "안녕하세요, 이것은 복제된 목소리로 하는 한국어 빠른 테스트입니다."
    }
}
