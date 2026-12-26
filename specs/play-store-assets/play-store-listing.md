# Kit de Ficha de Google Play — Stood Keyboard (`v1.0.0`)

Todo lo necesario para publicar **Stood Keyboard** (`com.quantizity.stoodKeyboard`) en Google Play Console en **Español** e **Inglés**.

---

## 1. Textos en Español (`es-ES`)

### Nombre de la aplicación *(14 / 30 caracteres)*
```text
Stood Keyboard
```

### Descripción breve *(75 / 80 caracteres)*
```text
Teclado offline con traducción y audios generados con tu propia voz clonada
```

### Descripción completa
```text
Stood Keyboard es un teclado Android centrado en la privacidad que te permite escribir en tu idioma y enviar notas de voz traducidas con tu propia voz, todo 100 % offline en tu dispositivo.

Habla en otros idiomas sin renunciar a tu voz ni subir tus grabaciones a la nube.

✨ Funciones principales
• Voz traducida directa desde el teclado: escribe un mensaje en WhatsApp, Telegram u otra app, tradúcelo y envíalo como audio (.m4a) con tu perfil de voz activo sin salir del chat.
• Clonación de voz local: graba una breve muestra o importa un audio para crear tus propios perfiles de voz. Todo se procesa y guarda únicamente en el almacenamiento privado de tu teléfono.
• 9 idiomas soportados: español, inglés, francés, alemán, portugués, italiano, chino mandarín, japonés y coreano (con detección automática de idioma).
• Escritura fluida por deslizamiento (swipe typing): diccionarios locales offline (ES/EN), tira de sugerencias, acentos por pulsación larga, números, símbolos y borrado continuo.
• Pipeline completo dentro de la app: traduce, sintetiza, preescucha y comparte audios en .m4a desde la pantalla de Inicio.
• Interfaz localizada en 8 idiomas: inglés, español, francés, portugués (PT), alemán, chino simplificado, coreano y japonés.
• Tema claro, oscuro o automático del sistema (Material 3).

🔒 Privacidad ante todo (Local-First)
• Sin cuentas de usuario, sin anuncios, sin rastreadores y sin analíticas.
• El procesamiento de voz, clonación, traducción y sugerencias se ejecuta en el dispositivo (funciona en modo avión una vez descargados los paquetes de idioma).
• Los campos de contraseña y datos sensibles se ignoran por completo y nunca se leen.
• El permiso de micrófono solo se solicita cuando decides grabar una muestra de voz para crear un perfil.
• Los perfiles de voz, los pesos del modelo y las preferencias están excluidos de las copias de seguridad en la nube de Android.

📥 Notas de uso
• Los paquetes de traducción offline (Google ML Kit) se descargan solo cuando tú lo indicas en la pestaña Idiomas (por defecto únicamente por Wi-Fi).
• Requiere dispositivo Android 8.0 o superior con arquitectura ARM64 (arm64-v8a).
```

### Notas de la versión `1.0.0` *(<= 500 caracteres)*
```text
Lanzamiento inicial de Stood Keyboard 1.0.0:
• Teclado Android con escritura por deslizamiento (swipe typing) y sugerencias locales.
• Traducción y detección automática de idioma 100 % offline en 9 idiomas.
• Clonación y síntesis de voz local con envío directo de audios (.m4a) desde el teclado.
• Onboarding guiado, verificación de integridad del modelo, 8 idiomas de interfaz y tema claro/oscuro Material 3.
```

---

## 2. Texts in English (`en-US` / `en-GB`)

### App name *(14 / 30 characters)*
```text
Stood Keyboard
```

### Short description *(76 / 80 characters)*
```text
Offline keyboard with local translation and voice notes in your cloned voice
```

### Full description
```text
Stood Keyboard is a privacy-first Android keyboard that lets you type in your own language and send translated voice notes in your own voice—100% offline on your device.

Communicate across languages without giving up your voice or uploading recordings to the cloud.

✨ Key features
• Translated voice straight from the keyboard: type a message in WhatsApp, Telegram, or any chat app, translate it, and send it as an .m4a voice note using your active voice profile without leaving the conversation.
• On-device voice cloning: record a short sample or import an audio clip to create your own local voice profiles. Everything is processed and stored strictly inside private app storage.
• 9 supported languages: English, Spanish, French, German, Portuguese, Italian, Mandarin Chinese, Japanese, and Korean (with automatic local language detection).
• Smooth swipe typing: bundled offline dictionaries (EN/ES), suggestion strip, long-press accents, numbers, symbols, and continuous backspace.
• Complete in-app pipeline: translate, synthesize, preview, and share .m4a voice notes right from the Home screen.
• Interface localized in 8 languages: English, Spanish, French, Portuguese (PT), German, Simplified Chinese, Korean, and Japanese.
• Material 3 Light, Dark, and System themes.

🔒 Privacy first (Local-First)
• No user accounts, no ads, no trackers, and no analytics.
• Voice cloning, speech synthesis, translation, and typing suggestions all run on your device (works in airplane mode once language packs are downloaded).
• Password and sensitive fields are completely ignored and never read.
• Microphone permission is only requested when you choose to record a voice sample to create a profile.
• Voice profiles, model weights, and local preferences are excluded from Android cloud backups.

📥 Usage notes
• Offline translation packs (Google ML Kit) are only downloaded when you explicitly choose them in the Languages tab (Wi-Fi only by default).
• Requires Android 8.0 or higher on an ARM64 (arm64-v8a) device.
```

### Release notes `1.0.0` *(<= 500 characters)*
```text
Initial release of Stood Keyboard 1.0.0:
• Android keyboard with swipe typing and local suggestion strip.
• 100% offline translation and automatic language detection across 9 languages.
• On-device voice cloning and synthesis with direct .m4a audio sending from the keyboard.
• Guided onboarding, model integrity verification, 8 UI languages, and Material 3 light/dark themes.
```

---

## 3. Activos gráficos incluidos en esta carpeta

| Recurso | Archivo | Dimensiones | Uso en Play Console |
| :--- | :--- | :--- | :--- |
| **Icono de la app** | `icon-512x512.png` | `512 × 512` (RGB PNG) | Gráfico principal → Icono de la aplicación |
| **Gráfico de funciones (ES)** | `feature-graphic-1024x500-es.png` | `1024 × 500` (RGB PNG) | Ficha en español → Gráfico de funciones |
| **Feature Graphic (EN)** | `feature-graphic-1024x500-en.png` | `1024 × 500` (RGB PNG) | English listing → Feature graphic |

### Capturas de pantalla recomendadas (hacer desde tu `SM-S938B`)
Google Play pide **entre 2 y 8 capturas de teléfono** (PNG/JPEG, 9:16 o 16:9, lado entre `320 px` y `3840 px`). Capturas sugeridas:
1. **Pantalla Inicio** (en modo claro u oscuro) con frase escrita, par `ES ↔ EN` y tarjeta de audio `.m4a` generado.
2. **Stood Keyboard abierto en WhatsApp/Telegram** mostrando la barra de voz y la tira de sugerencias / *swipe*.
3. **Pantalla Perfiles de voz** mostrando voces locales y botón de grabar/importar.
4. **Pantalla Idiomas** mostrando paquetes offline descargados y prueba rápida de traducción.
5. **Selector de idiomas (`LanguagePickerSheet`)** abierto mostrando la búsqueda limpia y badges ISO.
6. **Pantalla Ajustes** mostrando el tema *Teal Estratificado* (p. ej. modo oscuro) e idioma de la app.

---

## 4. Ajustes y formularios de Play Console

- **Categoría recomendada:** Productividad (*Productivity*) o Herramientas (*Tools*).
- **Etiquetas sugeridas:** Teclado (*Keyboard*), Traductor (*Translator*), Voz a texto / Audio, Productividad, Utilidades.
- **Correo de contacto:** el correo público de soporte de tu cuenta de desarrollador.
- **Política de privacidad:** sube [Stood_Keyboard_Privacy_Policy.docx](../Stood_Keyboard_Privacy_Policy.docx) a Google Drive (añadiendo tu correo de contacto), compártelo como lectura pública y pega la URL.
- **Seguridad de los datos (Data Safety):**
  - *¿La app recoge o comparte alguno de los tipos de datos de usuario obligatorios?* → **No** (no recopila ni transmite datos personales, de audio ni de texto a tus servidores; todo el procesamiento de voz/texto es local y el permiso `RECORD_AUDIO` se usa solo en el dispositivo).
  - *¿Usa SDKs de terceros?* → Menciona en la política de privacidad **Google ML Kit** (descarga explícita de paquetes de idiomas offline desde servidores de Google).
- **Anuncios:** **No**, la aplicación no contiene anuncios.
- **Acceso a la app:** **Toda la funcionalidad está disponible sin restricciones especiales** (no requiere inicio de sesión ni credenciales).
- **Público objetivo:** 13+ / Todos (sin contenido sensible).
- **Artefactos de la versión `1.0.0`:**
  - `android/app/release/app-release.aab`
  - `android/app/release/mapping.txt` *(archivo de desofuscación R8/ProGuard)*
  - `android/app/release/native-debug-symbols.zip` *(símbolos nativos)*
