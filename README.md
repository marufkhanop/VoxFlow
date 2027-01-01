# VoxFlow

**Developed by Maruf Khan X Ai Studio**

> Offline. Private. Your voice, converted into text.

VoxFlow is an Android voice-to-text application powered by TinyASR. It converts your speech into text directly on your device without relying on cloud transcription services.

With its floating microphone, you can dictate text while using other applications.

---

## ✨ Features

- **Fully Offline** — Transcribe speech directly on your device.
- **Floating Microphone** — Access voice transcription from anywhere.
- **Multiple Models** — Import, manage, and switch between speech models.
- **Fast Transcription** — Powered by the TinyASR native engine.
- **Privacy Focused** — Your audio is processed locally.
- **Easy Copying** — Copy transcripts with one tap.
- **Text Insertion** — Insert text into supported text fields.
- **Customizable** — Manage your models and application settings.

---

## 🚀 Getting Started

### 1. Install VoxFlow

Download the latest APK from the official GitHub Releases page.

**[⬇️ Download VoxFlow](https://github.com/marufkhanop/VoxFlow/releases)**

Install the APK and open the application.

### 2. Download a Speech Model

VoxFlow requires a compatible TinyASR model to recognize speech.

You can download models from the following source:

**[Download TinyASR Models — GitHub Releases](https://github.com/ampl0/tinyasr/releases/tag/v2.1)**

You can also visit the repository:

**[Browse the TinyASR GitHub Repository](https://github.com/ampl0/tinyasr)**

Choose a model according to the language you want to transcribe.

#### Which model should I download?

Here are some examples:

**Bengali**
- `bn.tzf.gz` — Bengali

**English and European languages**
- `en-es-it-pt.tzf.gz` — English, Spanish, Italian, Portuguese
- `fr-de.tzf.gz` — French, German

**Other languages**
- `en-ru-uk.tzf.gz` — English, Russian, Ukrainian
- `en-fa.tzf.gz` — English, Persian
- `hi-mr-ur.tzf.gz` — Hindi, Marathi, Urdu
- `ja.tzf.gz` — Japanese

**My recommendation:** If you primarily speak Bengali, start with `bn.tzf.gz`.

If you frequently speak English, choose a compatible model containing English.

There may be additional language packs available in the repository.

> **Important:** Download the compatible quantized runtime model files. Do not download training checkpoints (`.safetensors`), configuration files, or tokenizer folders.

### 3. Import Your Model

After downloading a model:

1. Open VoxFlow.
2. Navigate to the **Models** section.
3. Tap **Import Model**.
4. Select your downloaded model file.
5. If the importer requires an extracted `.tzf` file, extract the `.tzf.gz` archive first.
6. Wait for the import to finish.
7. Select the imported model as your active model.

Your model is now ready to use!

> You only need to import a model once. You can keep multiple models on your device and switch between them whenever you want.

---

## 🎙️ How to Use VoxFlow

Once your model is imported, you're ready to start.

### Step 1 — Enable Permissions

Open the **Permissions** section inside VoxFlow.

Enable the permissions required for the features you want to use:

- **Microphone:** Required for recording.
- **Display over other apps:** Required for the floating microphone.
- **Notifications:** Used to access and control the floating service.
- **Accessibility:** Required only for supported text insertion functionality.

Follow the instructions inside the application.

### Step 2 — Show the Floating Microphone

Activate the floating microphone from inside the application or through its notification.

A small microphone bubble will appear over other applications.

You can drag it anywhere on your screen.

### Step 3 — Start Speaking

1. Tap the floating microphone.
2. It expands into a recording capsule.
3. Speak naturally.
4. When you're finished, choose an action:

- **✕ Cancel:** Discard the recording.
- **✓ Confirm:** Stop recording and start transcription.

### Step 4 — Get Your Transcript

VoxFlow processes your recording using the selected TinyASR model.

Your speech is converted into text locally.

Depending on your selected output mode, you can:

- Insert the transcription into a supported text field.
- View the transcript in a floating text box.
- Copy the entire transcription to your clipboard.

**That's it! Speak, confirm, and get your text.**

---

## 🔄 How VoxFlow Works

The transcription process is simple:

```mermaid
flowchart TD
    A["Open VoxFlow"] --> B["Import TinyASR Model"]
    B --> C["Activate Floating Microphone"]
    C --> D["Tap Microphone"]
    D --> E["Speak"]
    E --> F{"Choose Action"}
    F -->|Cancel| G["Discard Recording"]
    F -->|Confirm| H["TinyASR Processing"]
    H --> I["Text Transcription"]
    I --> J{"Output Mode"}
    J --> K["Insert Text"]
    J --> L["Floating Transcript Box"]
    J --> M["Copy Text"]
```

VoxFlow uses on-device speech recognition. Your audio does not need to be sent to an online transcription service.

---

## 📦 Model Management

You can manage your speech models directly inside VoxFlow.

Available actions include:

- Import additional models.
- Switch between imported models.
- View your available models.
- Remove models you no longer need.

Different models support different languages. Make sure your active model supports the language you want to transcribe.

### Do I need to rebuild the application when downloading another model?

**No!**

The TinyASR engine is already integrated into VoxFlow.

You can import compatible model files without rebuilding the application or downloading another native engine.

---

## 🔒 Privacy & Offline Usage

VoxFlow is designed for offline transcription.

- Speech recognition runs locally on your device.
- No cloud transcription account is required.
- Imported models are stored on your device.
- Recordings are processed by the local engine.

An internet connection may be needed to download the APK or speech models. After setup, transcription can work without an internet connection.

---

## ❓ Troubleshooting

### The microphone bubble does not appear

Check whether the **Display over other apps** permission is enabled.

### The application cannot access my microphone

Check microphone permission in your Android settings.

### Transcription is not working

Make sure a compatible model is imported and selected.

### The model cannot be imported

Make sure you downloaded a compatible runtime model from the TinyASR repository.

If necessary, extract the `.tzf.gz` archive before importing it.

### The application is not inserting text

Check the relevant accessibility or insertion permissions.

Alternatively, use the floating transcript box and copy the text manually.

---

## 🔗 Links & Resources

**VoxFlow**

- [GitHub Repository](https://github.com/marufkhanop/VoxFlow)
- [Download Latest APK](https://github.com/marufkhanop/VoxFlow/releases)

**TinyASR**

- [Download Models — Release v2.1](https://github.com/ampl0/tinyasr/releases/tag/v2.1)
- [TinyASR GitHub Repository](https://github.com/ampl0/tinyasr)
- [Official TinyASR Hugging Face Repository](https://huggingface.co/TelegramMessenger/TinyASR)
  - [Official TinyASR Hugging Face Models](https://huggingface.co/TelegramMessenger/TinyASR/tree/main/models)

---

## 👨‍💻 Developer

**Maruf Khan**

GitHub: [@marufkhanop](https://github.com/marufkhanop)

Project: [VoxFlow](https://github.com/marufkhanop/VoxFlow)

For the latest source code, improvements, and application updates, visit the official repository.

---

<p align="center">

**VoxFlow**

*Simple voice-to-text, powered by your device.*

Made with care by **Maruf Khan**.

</p>
