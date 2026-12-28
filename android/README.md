# Rustube pour Android

Le compagnon de Rustube (PC) : écouter, trier, flammer. La musique vient de YouTube Music et n'est jamais
téléchargée sur le téléphone. Les bangers, les playlists et ce qui a été écouté se synchronisent par le dossier
caché de l'appli dans le Google Drive de l'utilisateur, au format décrit dans `docs/synchro.md` du dépôt du PC.

## Modules

- `core` : tout ce qui se vérifie sans téléphone. Clés (`Keys`), format et fusion (`Sync`), vues et gestes
  (`Library`), suite de la file (`Follow`), lecture des réponses de YouTube Music et de Deezer (`ytm`).
- `net` : le réseau, sans Android. YouTube Music, Deezer, Google Drive, NewPipe Extractor.
- `app` : l'appli. Base locale (Room), connexion Google, synchronisation en tâche de fond (WorkManager),
  lecteur (Media3) et écrans (Compose).

## Construire

Il faut un JDK 17 complet et les outils Android en ligne de commande (`sdk.dir` dans `local.properties`).

```sh
# une seule fois : lire et accepter les licences du SDK Android
~/android-sdk/cmdline-tools/latest/bin/sdkmanager --licenses

./gradlew :core:test :net:test      # les essais, sans SDK Android
./gradlew :app:testDebugUnitTest    # dessine chaque écran dans app/build/ecrans
./gradlew :app:assembleRelease      # l'APK : app/build/outputs/apk/release/app-release.apk
```

La clé de signature n'est pas dans le dépôt : `~/.rustube-android/keystore.properties` (`storeFile`,
`storePassword`, `keyAlias`, `keyPassword`). Sans ce fichier, l'APK « release » n'est pas signé.

## Connexion Google

L'appli n'a ni identifiant ni secret dans son code : Google la reconnaît à son nom de paquet (`com.rustube.app`)
et à l'empreinte SHA-1 de sa clé de signature, déclarés dans un client OAuth « Android » du même projet Google
Cloud que le PC (le dossier caché est propre au projet).

## Licence

GPL version 3 (voir `LICENSE` et `NOTICE.md`).
