# Constitución del Proyecto — Stood

> 🌐 **Idioma:** Español | [English](constitution.en.md)

## 1. Propósito
**Stood** es una suite de herramientas **100 % locales y orientadas a la privacidad** que combina traducción automática por IA y clonación/síntesis de voz en tiempo real mediante modelos ligeros capaces de ejecutarse en CPU (sin necesidad de GPU dedicada ni APIs de pago en la nube).

El proyecto aprovecha modelos TTS ultracompactos con clonación de voz local (específicamente `neuphonic/neutts-mini-1`) combinados con modelos locales de traducción y transcripción para derribar barreras idiomáticas manteniendo la identidad vocal del hablante.

## 2. Audiencia Objetivo
- **Usuarios de mensajería multilingüe (Android):** personas que se comunican en varios idiomas (trabajo, viajes, amigos, aprendizaje) y quieren escribir en su idioma y enviar notas de voz en otro idioma con su propia voz.
- **Consumidores de contenido audiovisual en navegador (PC):** personas que ven vídeos, cursos, conferencias o retransmisiones en directo en otros idiomas y quieren escucharlos doblados con la voz original del locutor, ejecutando todo en su propia CPU sin cuotas ni envío de datos a terceros.
- **Comunidad open-source y desarrolladores:** usuarios de Windows y Linux que puedan clonar el servidor local desde GitHub siguiendo instrucciones claras e instalar la extensión desde el catálogo de extensiones de navegadores Chromium.

## 3. Qué hace el proyecto (Alcance General)
Stood se compone de **dos productos independientes pero alineados** que se desarrollarán de forma secuencial:

### Producto 1 — Stood Keyboard (Android)
Una aplicación y teclado para Android que permite:
1. Grabar una breve muestra de voz del usuario y gestionar perfiles de voz clonada localmente.
2. Escribir texto en un idioma desde el teclado Android (o desde la interfaz integrada).
3. Traducir el texto de forma local al idioma destino elegido.
4. Sintetizar el audio traducido con la voz clonada del usuario y generar un fichero de audio listo para compartir directamente en apps de mensajería como WhatsApp o Telegram.
5. Entregarse como producto completo, firmado y listo para instalar en dispositivos Android reales.

### Producto 2 — Stood Dub (Extensión Chromium + Servidor Local PC)
Un sistema compuesto por una extensión para navegadores basados en Chromium (Chrome, Brave, Edge, etc.) y un servidor local multiplataforma (Windows y Linux) que permite:
1. Capturar el audio de una pestaña donde se reproduce un vídeo o un directo.
2. Transcribir, traducir y sintetizar el audio en tiempo real en la CPU del usuario, clonando la voz del hablante original.
3. Sustituir el audio original de la pestaña por el audio doblado en el idioma elegido.
4. Aplicar, siempre que sea técnicamente viable en el reproductor, un buffer/retardo al vídeo para sincronizar la imagen con el audio traducido; cuando no sea posible (p. ej. ciertos directos o reproductores), ofrecer reproducción continua con el retardo natural del procesamiento (~2–4 s).
5. Distribuirse públicamente: servidor en GitHub con guía clara para Windows y Linux, y extensión preparada para el market de extensiones de Chromium.

## 4. Objetivos y Principios Rectores
- **Privacidad por defecto (Local-First):** ningún audio del usuario ni de los vídeos sale del dispositivo hacia servidores externos.
- **Accesibilidad de hardware:** todo debe funcionar en CPU estándar (móviles Android ARM64 modernos y PCs convencionales sin GPU dedicada).
- **Calidad de producto final:** cada producto se completa de principio a fin (instalable, usable y documentado) antes de pasar al siguiente.
- **Desarrollo incremental y verificable:** el trabajo se divide en fases pequeñas, completas, medibles y revisables.
- **Disciplina tecnológica:** el stack está definido y controlado en `specs/tech-stack.md`; cualquier incorporación nueva requiere validación previa.

## 5. Fuera de Alcance
- Inyección de audio en llamadas telefónicas nativas (GSM/VoLTE) o en llamadas de apps de terceros (WhatsApp/Telegram) en Android.
- Creación de una app propia de llamadas VoIP.
- Dependencia obligatoria de servicios cloud o APIs de pago para traducción, STT o TTS.
