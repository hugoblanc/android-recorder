# Recorder

Personal Android app that records meetings and transcribes them with Mistral Voxtral, speakers separated.
The transcription starts by itself when a recording stops, or as soon as there is a network.
Mistral also suggests a title, which can be edited.

It is made for one phone (Pixel 8 Pro, Android 17), and its interface is in French.

## Set up

1. Plug the phone in, with USB debugging on.
2. Build and install: `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew installDebug`
3. Copy the Mistral API key, then run `./scripts/set-mistral-key.sh`.
4. Optional: run `./scripts/pair-mac.sh` to receive the transcripts on this Mac.

## Transcripts on the Mac

`pair-mac.sh` installs `mac/receiver.py` as a service that starts at login, and gives the phone its address, certificate and token.
The phone sends each transcript over TLS as soon as it is ready or edited, and tries again until the Mac answers.
Files land in `~/.meet-transcriber/transcripts/`, where the MCP server of meet-transcriber reads them.
The phone and the Mac must be on the same network.

To undo everything: `./scripts/pair-mac.sh remove`.

## Dictation keyboard

`DictationService` is a voice-only keyboard: it listens, sends the audio to Voxtral, types the text and gives way to the previous keyboard.
Any keyboard whose microphone key opens Android's voice input method can launch it, such as HeliBoard.
Gboard cannot: its microphone is tied to Google.
Android hands the microphone key to Google's own voice keyboard when both are enabled, so that one must be turned off in the system keyboard settings.

Before being typed, a dictation loses its hesitations and takes the tone of the app it goes to: `DictationStyle` holds the instructions.
If Mistral fails, answers instead of cleaning, or changes the language, the text is typed as it was heard.

## What leaves the phone

Recordings stay in the app's private storage, and are not backed up to the cloud.
Mistral receives the audio of meetings and dictations, the text to clean up or to title, the vocabulary, and the voice samples kept to recognise speakers: the owner's and those of other people.
Tell the people you record, and get their consent where the law asks for it.

## Fonts

Instrument Serif, Inter and JetBrains Mono are under the SIL Open Font License; their licences are in this repository.
