package com.quantizity.stoodKeyboard.ui.screens.profiles

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage

/**
 * Frases guía de lectura (duración recomendada ~10–14 s) y frases de prueba rápida por idioma.
 */
object VoiceProfileSamples {
    fun recordingGuideFor(language: SupportedLanguage): String = when (language) {
        SupportedLanguage.ES ->
            "Hola, estoy grabando mi voz para crear un perfil local. Me gusta hablar de forma clara, tranquila y natural, haciendo pequeñas pausas entre cada frase para que se distinga bien el ritmo, la entonación y los distintos sonidos de mi voz."
        SupportedLanguage.EN ->
            "Hello, I am recording my voice to create a local profile. I like speaking clearly, calmly, and naturally, pausing slightly between phrases so the microphone can capture my tone, rhythm, and the full range of everyday sounds."
        SupportedLanguage.FR ->
            "Bonjour, j'enregistre ma voix pour créer un profil local. Je parle calmement, clairement et naturellement, en faisant de courtes pauses entre les phrases afin de bien capter mon timbre, mon rythme et la variété des sons du quotidien."
        SupportedLanguage.DE ->
            "Hallo, ich nehme meine Stimme für ein lokales Profil auf. Ich spreche ruhig, deutlich und ganz natürlich und mache kurze Pausen zwischen den Sätzen, damit mein Klang, mein Rhythmus und verschiedene Laute gut aufgenommen werden."
        SupportedLanguage.PT ->
            "Olá, estou a gravar a minha voz para criar um perfil local. Falo de forma clara, tranquila e natural, fazendo pequenas pausas entre as frases para captar bem o meu timbre, o ritmo e os diferentes sons da minha voz."
        SupportedLanguage.IT ->
            "Ciao, sto registrando la mia voce per creare un profilo locale. Parlo in modo chiaro, calmo e naturale, facendo brevi pause tra una frase e l'altra per cogliere bene il mio timbro, il ritmo e la varietà dei suoni."
        SupportedLanguage.ZH ->
            "你好，我正在录制我的声音，用来创建本地语音配置文件。我习惯用清晰、平稳、自然的语气说话，并在句子之间稍微停顿，这样就能更准确地记录我的音色、节奏和日常发音特点。"
        SupportedLanguage.JA ->
            "こんにちは、ローカルの音声プロフィールを作成するために、自分の声を録音しています。はっきりとした落ち着いた自然な話し方を心がけ、文のあいだに少し間を置くことで、声の響きやリズムを丁寧に残します。"
        SupportedLanguage.KO ->
            "안녕하세요, 로컬 음성 프로필을 만들기 위해 제 목소리를 녹음하고 있습니다. 또렷하고 차분하며 자연스러운 말투로 이야기하고, 문장 사이에 짧은 쉼을 두어 제 목소리의 톤과 리듬을 잘 담아 보겠습니다."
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
