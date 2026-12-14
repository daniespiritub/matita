# 09 · Pubblicare Matita su Google Play

Stato al 2026-12-14. ✅ = già pronto nel progetto · 👤 = lo devi fare tu nella Play Console.

## Cosa è già pronto
- ✅ **Variante `play`**: nessun permesso Internet, nessun auto-aggiornamento (Play aggiorna da sé; la policy di Play limita `REQUEST_INSTALL_PACKAGES`). Permessi: solo fotocamera (scanner) e biometria (blocco opzionale).
- ✅ **API di destinazione 36 (Android 16)**: obbligatoria per le app nuove dal 31 agosto 2026.
- ✅ **Bundle AAB firmato**: `./gradlew :app:bundlePlayRelease` → `app/build/outputs/bundle/playRelease/app-play-release.aab`.
- ✅ **Scheda dello store** in spagnolo, italiano e inglese (titolo, descrizione breve e completa, novità, icona 512 px, immagine in evidenza 1024×500, 7 screenshot): `fastlane/metadata/android/` (rigenerabile con `python tools/make_store_listing.py`).
- ✅ **Informativa privacy** pubblica: https://github.com/daniespiritub/matita/blob/main/PRIVACY.md
- ✅ **Codice sorgente pubblico** (GPL-3.0): https://github.com/daniespiritub/matita

## Cosa devi fare tu
1. 👤 **Account sviluppatore Google Play**: quota una tantum di 25 USD e verifica dell'identità (documento). Per un account personale nuovo Google richiede un **test chiuso con almeno 12 tester per 14 giorni consecutivi** prima di poter pubblicare in produzione.
2. 👤 **Crea l'app** nella Play Console: nome «Matita», lingua predefinita, gratuita (non potrà mai diventare a pagamento), tipo «App».
3. 👤 **Firma**: attiva *Play App Signing* e registra come **chiave di caricamento** `keystore/matita-release.jks` (alias `matita`). **Fai subito un backup** del file e della password (in `signing.properties`, mai su git): senza, non potrai pubblicare aggiornamenti.
4. 👤 **Contenuti dell'app** (sezione *Criteri e programmi*), risposte suggerite:
   - Informativa privacy → l'URL qui sopra.
   - Accesso all'app → nessuna restrizione, nessun account.
   - Annunci → **No**.
   - *Sicurezza dei dati* → **Nessun dato raccolto né condiviso** (il profilo resta sul dispositivo; la variante Play non ha accesso a Internet).
   - Classificazione dei contenuti (questionario IARC) → strumento di produttività, nessun contenuto sensibile.
   - Pubblico di destinazione → include **minori di 13 anni** (la modalità semplice è pensata anche per bambini): si applicano le *Norme per le famiglie*; Matita le rispetta (nessun annuncio, nessuna raccolta di dati, nessun SDK di terze parti che raccolga dati).
   - App governative, finanziarie, sanitarie, VPN → No.
   - Permessi sensibili → fotocamera: «scansionare documenti».
5. 👤 **Carica** l'AAB in *Test chiuso*, invita i tester, poi passa a *Produzione* quando Google lo consente.

## Dopo la pubblicazione
- Ogni versione: aumentare `matita.versionCode` (Gradle property) e aggiungere `fastlane/metadata/android/<lingua>/changelogs/<versionCode>.txt`.
- La variante `github` continua a esistere per chi installa da GitHub (con auto-aggiornamento, soggetto alla verifica sviluppatori di Google).
