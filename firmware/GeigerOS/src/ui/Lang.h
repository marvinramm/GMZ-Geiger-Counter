// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Lang.h - texts of the display in all languages. The order of the languages is part of the
// protocol (setting "lang"): English, German, French, Spanish, Italian, Dutch.

#pragma once

#include <stdint.h>

#define GMZ_TEXTS(X) \
  X(Measure, "Measure", "Messen", "Mesure", "Medir", "Misura", "Meten") \
  X(History, "History", "Verlauf", "Historique", "Historial", "Storico", "Verloop") \
  X(Dosimeter, "Dose", "Dosis", "Dose", "Dosis", "Dose", "Dosis") \
  X(Count, "Count", "Zählen", "Compter", "Contar", "Conta", "Tellen") \
  X(Menu, "Menu", "Menü", "Menu", "Menú", "Menu", "Menu") \
  X(LevelNormal, "Normal", "Normal", "Normal", "Normal", "Normale", "Normaal") \
  X(LevelElevated, "Elevated", "Erhöht", "Élevé", "Elevado", "Elevato", "Verhoogd") \
  X(LevelHigh, "High", "Hoch", "Fort", "Alto", "Alto", "Hoog") \
  X(LevelAlarm, "Alarm", "Alarm", "Alarme", "Alarma", "Allarme", "Alarm") \
  X(LevelDanger, "Danger", "Gefahr", "Danger", "Peligro", "Pericolo", "Gevaar") \
  X(TotalDose, "Total dose", "Gesamtdosis", "Dose totale", "Dosis total", "Dose totale", "Totale dosis") \
  X(MaxRate, "Maximum", "Maximum", "Maximum", "Máximo", "Massimo", "Maximum") \
  X(Counts, "Counts", "Zählungen", "Impulsions", "Cuentas", "Conteggi", "Tellingen") \
  X(Uncertainty, "Uncertainty", "Unsicherheit", "Incertitude", "Incertidumbre", "Incertezza", "Onzekerheid") \
  X(Mean, "Mean", "Mittelwert", "Moyenne", "Media", "Media", "Gemiddelde") \
  X(Minimum, "Minimum", "Minimum", "Minimum", "Mínimo", "Minimo", "Minimum") \
  X(Minutes2, "2 min", "2 min", "2 min", "2 min", "2 min", "2 min") \
  X(Minutes60, "60 min", "60 min", "60 min", "60 min", "60 min", "60 min") \
  X(NoHistory, "The first minute is still being recorded", "Die erste Minute wird noch aufgezeichnet", "La première minute est en cours d'enregistrement", "Aún se está registrando el primer minuto", "Il primo minuto è in registrazione", "De eerste minuut wordt nog opgenomen") \
  X(Head, "Head", "Kopf", "Tête", "Cabeza", "Testa", "Hoofd") \
  X(UpperBody, "Upper body", "Oberkörper", "Haut du corps", "Tronco", "Busto", "Bovenlichaam") \
  X(LowerBody, "Lower body", "Unterkörper", "Bas du corps", "Parte inferior", "Parte inferiore", "Onderlichaam") \
  X(EffectiveDose, "Effective dose", "Effektive Dosis", "Dose efficace", "Dosis efectiva", "Dose efficace", "Effectieve dosis") \
  X(Organs, "Organs", "Organe", "Organes", "Órganos", "Organi", "Organen") \
  X(OrgansInfo, "Total dose × tissue weighting factor (ICRP 103)", "Gesamtdosis × Gewebe-Wichtungsfaktor (ICRP 103)", "Dose totale × facteur de pondération tissulaire (CIPR 103)", "Dosis total × factor de ponderación tisular (ICRP 103)", "Dose totale × fattore di ponderazione dei tessuti (ICRP 103)", "Totale dosis × weefselwegingsfactor (ICRP 103)") \
  X(RedMarrow, "Red bone marrow", "Rotes Knochenmark", "Moelle rouge", "Médula ósea roja", "Midollo rosso", "Rood beenmerg") \
  X(Colon, "Colon", "Dickdarm", "Côlon", "Colon", "Colon", "Dikke darm") \
  X(Lungs, "Lungs", "Lunge", "Poumons", "Pulmones", "Polmoni", "Longen") \
  X(Stomach, "Stomach", "Magen", "Estomac", "Estómago", "Stomaco", "Maag") \
  X(Breast, "Breast", "Brust", "Sein", "Mama", "Mammella", "Borst") \
  X(Remainder, "Remaining tissue", "Restliches Gewebe", "Autres tissus", "Otros tejidos", "Altri tessuti", "Overig weefsel") \
  X(Gonads, "Gonads", "Keimdrüsen", "Gonades", "Gónadas", "Gonadi", "Geslachtsklieren") \
  X(Bladder, "Bladder", "Blase", "Vessie", "Vejiga", "Vescica", "Blaas") \
  X(Oesophagus, "Oesophagus", "Speiseröhre", "Œsophage", "Esófago", "Esofago", "Slokdarm") \
  X(Liver, "Liver", "Leber", "Foie", "Hígado", "Fegato", "Lever") \
  X(Thyroid, "Thyroid", "Schilddrüse", "Thyroïde", "Tiroides", "Tiroide", "Schildklier") \
  X(Skin, "Skin", "Haut", "Peau", "Piel", "Pelle", "Huid") \
  X(BoneSurface, "Bone surface", "Knochenoberfläche", "Surface osseuse", "Superficie ósea", "Superficie ossea", "Botoppervlak") \
  X(Brain, "Brain", "Gehirn", "Cerveau", "Cerebro", "Cervello", "Hersenen") \
  X(Salivary, "Salivary glands", "Speicheldrüsen", "Glandes salivaires", "Glándulas salivales", "Ghiandole salivari", "Speekselklieren") \
  X(TimedCount, "Timed count", "Zeitmessung", "Comptage", "Medición", "Conteggio", "Tijdmeting") \
  X(Duration, "Duration", "Dauer", "Durée", "Duración", "Durata", "Duur") \
  X(SaveToCard, "Save to SD card", "Auf SD sichern", "Sur la carte SD", "Guardar en la SD", "Salva su scheda SD", "Op SD-kaart opslaan") \
  X(Start, "Start", "Start", "Démarrer", "Iniciar", "Avvia", "Start") \
  X(Stop, "Stop", "Stopp", "Arrêter", "Parar", "Ferma", "Stop") \
  X(NewCount, "New count", "Neue Messung", "Nouveau", "Nueva medición", "Nuovo", "Nieuwe meting") \
  X(Remaining, "remaining", "verbleibend", "restant", "restante", "rimanenti", "resterend") \
  X(Result, "Result", "Ergebnis", "Résultat", "Resultado", "Risultato", "Resultaat") \
  X(DoseRate, "Dose rate", "Dosisleistung", "Débit de dose", "Tasa de dosis", "Rateo di dose", "Dosistempo") \
  X(Tube, "Counter tube", "Zählrohr", "Tube compteur", "Tubo contador", "Tubo contatore", "Telbuis") \
  X(Internal, "Internal", "Intern", "Interne", "Interno", "Interno", "Intern") \
  X(External, "External", "Extern", "Externe", "Externo", "Esterno", "Extern") \
  X(ExternalModel, "External tube", "Externes Zählrohr", "Tube externe", "Tubo externo", "Tubo esterno", "Externe telbuis") \
  X(Voltage, "Voltage", "Spannung", "Tension", "Tensión", "Tensione", "Spanning") \
  X(DeadTime, "Dead time", "Totzeit", "Temps mort", "Tiempo muerto", "Tempo morto", "Dode tijd") \
  X(Factor, "Factor", "Faktor", "Facteur", "Factor", "Fattore", "Factor") \
  X(DataSheet, "data sheet", "Datenblatt", "fiche technique", "hoja de datos", "scheda tecnica", "datasheet") \
  X(Calibrated, "calibrated", "kalibriert", "étalonné", "calibrado", "calibrato", "gekalibreerd") \
  X(Calibrate, "Calibrate tube", "Zählrohr kalibrieren", "Étalonner le tube", "Calibrar el tubo", "Calibra il tubo", "Telbuis kalibreren") \
  X(CalibrationInfo, "Compares the external tube with the internal one. Place both side by side at the same distance from the source. The more counts, the better the result.", "Vergleicht das externe Zählrohr mit dem internen. Lege beide nebeneinander, im gleichen Abstand zur Quelle. Je mehr Impulse, desto genauer das Ergebnis.", "Compare le tube externe au tube interne. Placez-les côte à côte, à la même distance de la source. Plus il y a d'impulsions, plus c'est précis.", "Compara el tubo externo con el interno. Colócalos uno junto al otro, a la misma distancia de la fuente. Cuantos más pulsos, mejor el resultado.", "Confronta il tubo esterno con quello interno. Mettili affiancati, alla stessa distanza dalla sorgente. Più impulsi ci sono, più è preciso.", "Vergelijkt de externe telbuis met de interne. Leg ze naast elkaar, op gelijke afstand van de bron. Hoe meer pulsen, hoe nauwkeuriger.") \
  X(CalibrationWait, "Do not move the device or the tube", "Gerät und Zählrohr nicht bewegen", "Ne bougez ni l'appareil ni le tube", "No muevas el aparato ni el tubo", "Non muovere lo strumento né il tubo", "Apparaat en telbuis niet bewegen") \
  X(CalibrationDone, "Calibration finished", "Kalibrierung fertig", "Étalonnage terminé", "Calibración terminada", "Calibrazione terminata", "Kalibratie klaar") \
  X(CalibrationFailed, "Calibration failed", "Kalibrierung fehlgeschlagen", "Échec de l'étalonnage", "Calibración fallida", "Calibrazione non riuscita", "Kalibratie mislukt") \
  X(NoInternalPulses, "The internal tube gives no pulses.", "Das interne Zählrohr liefert keine Impulse.", "Le tube interne ne donne aucune impulsion.", "El tubo interno no da pulsos.", "Il tubo interno non dà impulsi.", "De interne telbuis geeft geen pulsen.") \
  X(NoExternalPulses, "The external tube gives no pulses. Check the connection and the model.", "Das externe Zählrohr liefert keine Impulse. Prüfe Anschluss und Modell.", "Le tube externe ne donne aucune impulsion. Vérifiez la connexion et le modèle.", "El tubo externo no da pulsos. Comprueba la conexión y el modelo.", "Il tubo esterno non dà impulsi. Controlla il collegamento e il modello.", "De externe telbuis geeft geen pulsen. Controleer aansluiting en model.") \
  X(TooFewCounts, "Too few pulses. Measure longer or use a source.", "Zu wenige Impulse. Miss länger oder nutze eine Quelle.", "Trop peu d'impulsions. Mesurez plus longtemps ou utilisez une source.", "Muy pocos pulsos. Mide más tiempo o usa una fuente.", "Troppo pochi impulsi. Misura più a lungo o usa una sorgente.", "Te weinig pulsen. Meet langer of gebruik een bron.") \
  X(OutOfRange, "The result is not plausible. Check the position of the tubes.", "Das Ergebnis ist nicht plausibel. Prüfe die Lage der Zählrohre.", "Le résultat n'est pas plausible. Vérifiez la position des tubes.", "El resultado no es plausible. Comprueba la posición de los tubos.", "Il risultato non è plausibile. Controlla la posizione dei tubi.", "Het resultaat is niet aannemelijk. Controleer de plaats van de telbuizen.") \
  X(PerTube, "per tube", "pro Zählrohr", "par tube", "por tubo", "per tubo", "per telbuis") \
  X(Apply, "Apply", "Übernehmen", "Appliquer", "Aplicar", "Applica", "Toepassen") \
  X(Discard, "Discard", "Verwerfen", "Rejeter", "Descartar", "Scarta", "Verwerpen") \
  X(UseDataSheet, "Use data sheet value", "Datenblattwert nutzen", "Valeur de la fiche", "Usar hoja de datos", "Usa scheda tecnica", "Datasheetwaarde") \
  X(SoundAlarm, "Sound and alarm", "Ton und Alarm", "Son et alarme", "Sonido y alarma", "Suono e allarme", "Geluid en alarm") \
  X(Clicks, "Clicks", "Klickton", "Clics", "Clics", "Clic", "Klikken") \
  X(StatusLight, "Status light", "Status-LED", "Voyant", "Luz de estado", "Spia di stato", "Statuslampje") \
  X(AlarmRate, "Alarm: dose rate", "Alarm: Dosisleistung", "Alarme : débit", "Alarma: tasa", "Allarme: rateo", "Alarm: tempo") \
  X(AlarmDose, "Alarm: total dose", "Alarm: Gesamtdosis", "Alarme : dose", "Alarma: dosis", "Allarme: dose", "Alarm: dosis") \
  X(Display, "Display", "Anzeige", "Affichage", "Pantalla", "Schermo", "Scherm") \
  X(Brightness, "Brightness", "Helligkeit", "Luminosité", "Brillo", "Luminosità", "Helderheid") \
  X(DisplayOff, "Display off after", "Display aus nach", "Extinction après", "Apagar tras", "Spegni dopo", "Scherm uit na") \
  X(Never, "Never", "Nie", "Jamais", "Nunca", "Mai", "Nooit") \
  X(AccentColor, "Accent colour", "Akzentfarbe", "Couleur d'accent", "Color de acento", "Colore", "Accentkleur") \
  X(RotateDisplay, "Rotate display", "Display drehen", "Pivoter l'écran", "Girar pantalla", "Ruota schermo", "Scherm draaien") \
  X(MainView, "Main view", "Hauptansicht", "Vue principale", "Vista principal", "Vista principale", "Hoofdweergave") \
  X(ViewGauge, "Ring", "Ring", "Anneau", "Anillo", "Anello", "Ring") \
  X(ViewNeedle, "Needle", "Zeiger", "Aiguille", "Aguja", "Ago", "Wijzer") \
  X(TouchCalibration, "Calibrate touch", "Touch kalibrieren", "Calibrer l'écran", "Calibrar táctil", "Calibra touch", "Touch kalibreren") \
  X(TouchTarget, "Touch the centre of the cross with the stylus", "Tippe mit dem Stift genau auf das Kreuz", "Touchez le centre de la croix avec le stylet", "Toca el centro de la cruz con el lápiz", "Tocca il centro della croce con la penna", "Raak het midden van het kruis aan met de pen") \
  X(TouchCheck, "Touch the button to keep the calibration", "Tippe auf den Knopf, um die Kalibrierung zu behalten", "Touchez le bouton pour garder le calibrage", "Toca el botón para conservar la calibración", "Tocca il pulsante per mantenere la calibrazione", "Raak de knop aan om de kalibratie te bewaren") \
  X(General, "General", "Allgemein", "Général", "General", "Generale", "Algemeen") \
  X(Language, "Language", "Sprache", "Langue", "Idioma", "Lingua", "Taal") \
  X(Unit, "Dose unit", "Dosiseinheit", "Unité de dose", "Unidad de dosis", "Unità di dose", "Dosiseenheid") \
  X(Averaging, "Averaging", "Mittelung", "Moyennage", "Promedio", "Media", "Middeling") \
  X(Automatic, "Automatic", "Automatisch", "Automatique", "Automático", "Automatica", "Automatisch") \
  X(Fast, "Fast (5 s)", "Schnell (5 s)", "Rapide (5 s)", "Rápido (5 s)", "Veloce (5 s)", "Snel (5 s)") \
  X(Medium, "Normal (60 s)", "Normal (60 s)", "Normal (60 s)", "Normal (60 s)", "Normale (60 s)", "Normaal (60 s)") \
  X(Slow, "Slow (180 s)", "Langsam (180 s)", "Lent (180 s)", "Lento (180 s)", "Lenta (180 s)", "Langzaam (180 s)") \
  X(DateTime, "Date and time", "Datum und Uhrzeit", "Date et heure", "Fecha y hora", "Data e ora", "Datum en tijd") \
  X(Time12, "12-hour clock", "12-Stunden-Uhr", "Format 12 heures", "Formato 12 horas", "Formato 12 ore", "12-uursklok") \
  X(Bluetooth, "Bluetooth", "Bluetooth", "Bluetooth", "Bluetooth", "Bluetooth", "Bluetooth") \
  X(BleInfo, "Open the app GMZ Connect and choose this device:", "Öffne die App GMZ Connect und wähle dieses Gerät:", "Ouvrez l'appli GMZ Connect et choisissez cet appareil :", "Abre la app GMZ Connect y elige este aparato:", "Apri l'app GMZ Connect e scegli questo dispositivo:", "Open de app GMZ Connect en kies dit apparaat:") \
  X(BlePaused, "Bluetooth pauses while Wi-Fi is on. Switch off Wi-Fi to use the app:", "Bluetooth pausiert, solange WLAN an ist. Schalte WLAN aus, um die App zu nutzen:", "Le Bluetooth est en pause tant que le Wi-Fi est actif. Désactivez le Wi-Fi pour utiliser l'appli :", "El Bluetooth se pausa mientras el Wi-Fi está activo. Apaga el Wi-Fi para usar la app:", "Il Bluetooth è in pausa finché il Wi-Fi è attivo. Disattiva il Wi-Fi per usare l'app:", "Bluetooth pauzeert zolang wifi aan is. Zet wifi uit om de app te gebruiken:") \
  X(Paused, "Paused", "Pausiert", "En pause", "En pausa", "In pausa", "Gepauzeerd") \
  X(Connected, "Connected", "Verbunden", "Connecté", "Conectado", "Connesso", "Verbonden") \
  X(NotConnected, "Not connected", "Nicht verbunden", "Non connecté", "No conectado", "Non connesso", "Niet verbonden") \
  X(PairedPhones, "Paired phones", "Gekoppelte Handys", "Téléphones associés", "Móviles vinculados", "Telefoni associati", "Gekoppelde telefoons") \
  X(ForgetPhones, "Remove all phones", "Alle Handys entfernen", "Supprimer tous", "Quitar todos", "Rimuovi tutti", "Alles verwijderen") \
  X(PairingCode, "Enter this code on your phone", "Gib diesen Code auf dem Handy ein", "Saisissez ce code sur le téléphone", "Introduce este código en el móvil", "Inserisci questo codice sul telefono", "Voer deze code in op je telefoon") \
  X(WebPin, "Enter this PIN in the browser", "Gib diese PIN im Browser ein", "Saisissez ce code dans le navigateur", "Introduce este PIN en el navegador", "Inserisci questo PIN nel browser", "Voer deze pincode in de browser in") \
  X(Wifi, "Wi-Fi", "WLAN", "Wi-Fi", "Wi-Fi", "Wi-Fi", "Wifi") \
  X(Off, "Off", "Aus", "Désactivé", "Apagado", "Spento", "Uit") \
  X(OwnNetwork, "Hotspot", "Hotspot", "Hotspot", "Hotspot", "Hotspot", "Hotspot") \
  X(JoinNetwork, "Home network", "Heimnetz", "Réseau local", "Red local", "Rete di casa", "Thuisnetwerk") \
  X(ScanToConnect, "Scan to connect, then open the address", "Scannen zum Verbinden, dann die Adresse öffnen", "Scannez pour vous connecter, puis ouvrez l'adresse", "Escanea para conectar y abre la dirección", "Scansiona per connetterti, poi apri l'indirizzo", "Scan om te verbinden en open het adres") \
  X(ScanToOpen, "Scan or open in the browser", "Scannen oder im Browser öffnen", "Scannez ou ouvrez dans le navigateur", "Escanea o abre en el navegador", "Scansiona o apri nel browser", "Scan of open in de browser") \
  X(Password, "Password", "Passwort", "Mot de passe", "Contraseña", "Password", "Wachtwoord") \
  X(ChooseNetwork, "Choose network", "Netz wählen", "Choisir le réseau", "Elegir red", "Scegli rete", "Netwerk kiezen") \
  X(Searching, "Searching…", "Suche…", "Recherche…", "Buscando…", "Ricerca…", "Zoeken…") \
  X(Connecting, "Connecting…", "Verbinde…", "Connexion…", "Conectando…", "Connessione…", "Verbinden…") \
  X(NothingFound, "Nothing found", "Nichts gefunden", "Rien trouvé", "Nada encontrado", "Nessun risultato", "Niets gevonden") \
  X(LogoutBrowsers, "Log out all browsers", "Alle Browser abmelden", "Déconnecter tout", "Cerrar sesiones", "Disconnetti tutti", "Alle browsers afmelden") \
  X(SdCard, "SD card", "SD-Karte", "Carte SD", "Tarjeta SD", "Scheda SD", "SD-kaart") \
  X(NoCard, "No card inserted", "Keine Karte eingelegt", "Aucune carte", "Sin tarjeta", "Nessuna scheda", "Geen kaart geplaatst") \
  X(CardError, "The card can't be read. Format it with FAT32.", "Die Karte ist nicht lesbar. Formatiere sie mit FAT32.", "Carte illisible. Formatez-la en FAT32.", "No se puede leer. Formatéala en FAT32.", "Scheda illeggibile. Formattala in FAT32.", "Kaart niet leesbaar. Formatteer hem met FAT32.") \
  X(Used, "Used", "Belegt", "Utilisé", "Usado", "Usato", "Gebruikt") \
  X(Logs, "Logs", "Messprotokolle", "Journaux", "Registros", "Registri", "Logboeken") \
  X(CardUpdate, "Firmware update: copy the .gmz file as firmware.gmz to the card.", "Firmware-Update: .gmz-Datei als firmware.gmz auf die Karte kopieren.", "Mise à jour : copiez le fichier .gmz sous le nom firmware.gmz.", "Actualización: copia el archivo .gmz como firmware.gmz.", "Aggiornamento: copia il file .gmz come firmware.gmz.", "Update: kopieer het .gmz-bestand als firmware.gmz.") \
  X(System, "System", "System", "Système", "Sistema", "Sistema", "Systeem") \
  X(Version, "Version", "Version", "Version", "Versión", "Versione", "Versie") \
  X(Hardware, "Hardware", "Hardware", "Matériel", "Hardware", "Hardware", "Hardware") \
  X(SerialNumber, "Serial number", "Seriennummer", "Numéro de série", "Número de serie", "Numero di serie", "Serienummer") \
  X(Uptime, "Running for", "Laufzeit", "En marche depuis", "Encendido", "Acceso da", "Aan sinds") \
  X(ChargeCycles, "Charge cycles", "Ladezyklen", "Cycles de charge", "Ciclos de carga", "Cicli di carica", "Laadcycli") \
  X(Battery, "Battery", "Akku", "Batterie", "Batería", "Batteria", "Accu") \
  X(Memory, "Free memory", "Freier Speicher", "Mémoire libre", "Memoria libre", "Memoria libera", "Vrij geheugen") \
  X(CpuLoad, "Load core 0 / 1", "Last Kern 0 / 1", "Charge cœur 0 / 1", "Carga núcleo 0 / 1", "Carico core 0 / 1", "Belasting kern 0 / 1") \
  X(Update, "Firmware update", "Firmware-Update", "Mise à jour", "Actualización", "Aggiornamento", "Firmware-update") \
  X(UpdateInfo, "Install updates with the app GMZ Connect, in the web interface or from the SD card.", "Updates installierst du mit der App GMZ Connect, in der Weboberfläche oder von der SD-Karte.", "Installez les mises à jour avec l'appli GMZ Connect, l'interface web ou la carte SD.", "Instala actualizaciones con la app GMZ Connect, la interfaz web o la tarjeta SD.", "Installa gli aggiornamenti con l'app GMZ Connect, l'interfaccia web o la scheda SD.", "Installeer updates met de app GMZ Connect, de webinterface of de SD-kaart.") \
  X(Updating, "Installing update", "Update wird installiert", "Installation…", "Instalando…", "Installazione…", "Update installeren") \
  X(DontSwitchOff, "Don't switch the device off", "Gerät nicht ausschalten", "N'éteignez pas l'appareil", "No apagues el aparato", "Non spegnere lo strumento", "Zet het apparaat niet uit") \
  X(UpdateDone, "Update installed. Restarting…", "Update installiert. Neustart…", "Installé. Redémarrage…", "Instalado. Reiniciando…", "Installato. Riavvio…", "Geïnstalleerd. Herstarten…") \
  X(UpdateFailed, "Update failed", "Update fehlgeschlagen", "Échec de la mise à jour", "Actualización fallida", "Aggiornamento non riuscito", "Update mislukt") \
  X(ErrPackage, "This is not a firmware package for GeigerOS.", "Das ist kein Firmware-Paket für GeigerOS.", "Ce n'est pas un paquet GeigerOS.", "No es un paquete de GeigerOS.", "Non è un pacchetto GeigerOS.", "Dit is geen pakket voor GeigerOS.") \
  X(ErrModel, "This firmware is made for another model.", "Diese Firmware ist für ein anderes Modell.", "Ce firmware est destiné à un autre modèle.", "Este firmware es para otro modelo.", "Questo firmware è per un altro modello.", "Deze firmware is voor een ander model.") \
  X(ErrRevision, "This firmware doesn't support this board revision.", "Diese Firmware passt nicht zu dieser Platinen-Revision.", "Ce firmware ne prend pas en charge cette révision.", "Este firmware no admite esta revisión.", "Questo firmware non supporta questa revisione.", "Deze firmware ondersteunt deze revisie niet.") \
  X(ErrTransfer, "The transfer was interrupted. The old version is still installed.", "Die Übertragung wurde unterbrochen. Die alte Version ist weiter installiert.", "Transfert interrompu. L'ancienne version reste installée.", "Transferencia interrumpida. Sigue la versión anterior.", "Trasferimento interrotto. Resta la versione precedente.", "Overdracht onderbroken. De oude versie blijft geïnstalleerd.") \
  X(ErrChecksum, "The file is damaged. The old version is still installed.", "Die Datei ist beschädigt. Die alte Version ist weiter installiert.", "Fichier endommagé. L'ancienne version reste installée.", "Archivo dañado. Sigue la versión anterior.", "File danneggiato. Resta la versione precedente.", "Bestand beschadigd. De oude versie blijft geïnstalleerd.") \
  X(ErrLayout, "GeigerOS 2 has to be installed once over USB. See the instructions on GitHub.", "GeigerOS 2 muss einmal über USB installiert werden. Die Anleitung steht auf GitHub.", "GeigerOS 2 doit être installé une fois par USB. Voir GitHub.", "GeigerOS 2 debe instalarse una vez por USB. Mira GitHub.", "GeigerOS 2 va installato una volta via USB. Vedi GitHub.", "GeigerOS 2 moet eenmaal via USB worden geïnstalleerd. Zie GitHub.") \
  X(FactoryReset, "Factory settings", "Werkseinstellungen", "Réglages d'usine", "Ajustes de fábrica", "Dati di fabbrica", "Fabrieksinstellingen") \
  X(FactoryResetAsk, "Delete all settings, calibrations and paired phones?", "Alle Einstellungen, Kalibrierungen und Kopplungen löschen?", "Supprimer réglages, étalonnages et associations ?", "¿Borrar ajustes, calibraciones y vínculos?", "Eliminare impostazioni, calibrazioni e associazioni?", "Alle instellingen, kalibraties en koppelingen wissen?") \
  X(Restart, "Restart", "Neustart", "Redémarrer", "Reiniciar", "Riavvia", "Herstarten") \
  X(PowerOff, "Switch off", "Ausschalten", "Éteindre", "Apagar", "Spegni", "Uitschakelen") \
  X(PowerOffAsk, "Switch the device off?", "Gerät ausschalten?", "Éteindre l'appareil ?", "¿Apagar el aparato?", "Spegnere lo strumento?", "Apparaat uitschakelen?") \
  X(Unplug, "Unplug the USB cable to switch off completely", "Zum vollständigen Ausschalten USB-Kabel abziehen", "Débranchez le câble USB pour éteindre", "Desconecta el cable USB para apagar", "Scollega il cavo USB per spegnere", "Koppel de USB-kabel los om uit te schakelen") \
  X(Standby, "Standby", "Standby", "Veille", "Reposo", "Standby", "Stand-by") \
  X(StandbyAsk, "The measurement pauses. Touch the display to wake the device.", "Die Messung pausiert. Tippe auf das Display, um das Gerät zu wecken.", "La mesure s'arrête. Touchez l'écran pour réveiller l'appareil.", "La medición se detiene. Toca la pantalla para despertarlo.", "La misura si ferma. Tocca lo schermo per riattivarlo.", "De meting pauzeert. Raak het scherm aan om te wekken.") \
  X(Lock, "Lock", "Sperren", "Verrouiller", "Bloquear", "Blocca", "Vergrendel") \
  X(HoldToUnlock, "Hold to unlock", "Zum Entsperren halten", "Maintenir pour déverrouiller", "Mantén para desbloquear", "Tieni premuto per sbloccare", "Vasthouden om te openen") \
  X(PowerSave, "Power saving", "Energiesparen", "Économie", "Ahorro", "Risparmio", "Spaarstand") \
  X(Light, "LED", "LED", "LED", "LED", "LED", "LED") \
  X(Sound, "Sound", "Ton", "Son", "Sonido", "Suono", "Geluid") \
  X(Rotate, "Rotate", "Drehen", "Pivoter", "Girar", "Ruota", "Draaien") \
  X(AlarmTitle, "Radiation alarm", "Strahlungsalarm", "Alarme radiation", "Alarma de radiación", "Allarme radiazioni", "Stralingsalarm") \
  X(AlarmDoseText, "The total dose has reached the limit", "Die Gesamtdosis hat die Grenze erreicht", "La dose totale a atteint la limite", "La dosis total ha llegado al límite", "La dose totale ha raggiunto il limite", "De totale dosis heeft de grens bereikt") \
  X(Silence, "Silence", "Stumm schalten", "Couper le son", "Silenciar", "Silenzia", "Dempen") \
  X(ResetValue, "Reset this value?", "Diesen Wert zurücksetzen?", "Réinitialiser cette valeur ?", "¿Restablecer este valor?", "Azzerare questo valore?", "Deze waarde wissen?") \
  X(Reset, "Reset", "Zurücksetzen", "Réinitialiser", "Restablecer", "Azzera", "Wissen") \
  X(Cancel, "Cancel", "Abbrechen", "Annuler", "Cancelar", "Annulla", "Annuleren") \
  X(Ok, "OK", "OK", "OK", "OK", "OK", "OK") \
  X(Close, "Close", "Schließen", "Fermer", "Cerrar", "Chiudi", "Sluiten") \
  X(Save, "Save", "Speichern", "Enregistrer", "Guardar", "Salva", "Opslaan") \
  X(Continue, "Continue", "Weiter", "Continuer", "Continuar", "Continua", "Verder") \
  X(Welcome, "Welcome", "Willkommen", "Bienvenue", "Bienvenido", "Benvenuto", "Welkom") \
  X(WelcomeText, "Thank you for using the GMZ-06. It is ready to measure.", "Danke, dass du den GMZ-06 nutzt. Er ist bereit zum Messen.", "Merci d'utiliser le GMZ-06. Il est prêt à mesurer.", "Gracias por usar el GMZ-06. Está listo para medir.", "Grazie per aver scelto il GMZ-06. È pronto a misurare.", "Bedankt voor het gebruik van de GMZ-06. Hij is klaar om te meten.") \
  X(NotDosimeter, "This is a measuring and teaching device, not a calibrated dosimeter.", "Dies ist ein Mess- und Lehrgerät, kein geeichtes Dosimeter.", "Appareil de mesure et d'enseignement, pas un dosimètre étalonné.", "Aparato de medida y enseñanza, no un dosímetro calibrado.", "Strumento di misura e didattico, non un dosimetro certificato.", "Dit is een meet- en leerapparaat, geen geijkte dosismeter.") \
  X(SetupInfo, "Set up your GMZ-06 in a few steps. Everything can be changed later in the menu.", "Richte deinen GMZ-06 in wenigen Schritten ein. Alles lässt sich später im Menü ändern.", "Configurez votre GMZ-06 en quelques étapes. Tout reste modifiable dans le menu.", "Configura tu GMZ-06 en unos pasos. Todo se puede cambiar después en el menú.", "Configura il GMZ-06 in pochi passi. Tutto si può cambiare in seguito dal menu.", "Stel je GMZ-06 in een paar stappen in. Alles is later te wijzigen in het menu.") \
  X(SetupAgain, "Run setup again", "Neu einrichten", "Refaire la configuration", "Repetir configuración", "Ripeti configurazione", "Opnieuw instellen") \
  X(AllSet, "All set", "Alles bereit", "Tout est prêt", "Todo listo", "Tutto pronto", "Alles klaar") \
  X(DeviceName, "Name", "Name", "Nom", "Nombre", "Nome", "Naam") \
  X(NameInfo, "Shown on the display, in the app and in the web interface.", "Erscheint auf dem Display, in der App und in der Weboberfläche.", "Affiché sur l'écran, dans l'appli et l'interface web.", "Aparece en la pantalla, la app y la interfaz web.", "Appare sul display, nell'app e nell'interfaccia web.", "Zichtbaar op het scherm, in de app en in de webinterface.") \
  X(Measurement, "Measurement", "Messung", "Mesure", "Medición", "Misura", "Meting") \
  X(Look, "Appearance", "Aussehen", "Apparence", "Apariencia", "Aspetto", "Uiterlijk") \
  X(Connections, "Connections", "Verbindungen", "Connexions", "Conexiones", "Connessioni", "Verbindingen") \
  X(ConnectInfo, "With the app GMZ Connect you measure, configure and update from your phone. Without the app, the browser does the same over Wi-Fi.", "Mit der App GMZ Connect misst, steuerst und aktualisierst du vom Handy aus. Ohne App geht das per WLAN im Browser.", "Avec l'appli GMZ Connect, mesurez, réglez et mettez à jour depuis le téléphone. Sans l'appli, le navigateur suffit en Wi-Fi.", "Con la app GMZ Connect mides, configuras y actualizas desde el móvil. Sin la app, sirve el navegador por Wi-Fi.", "Con l'app GMZ Connect misuri, configuri e aggiorni dal telefono. Senza app basta il browser via Wi-Fi.", "Met de app GMZ Connect meet, bedien en update je vanaf je telefoon. Zonder app kan dat via wifi in de browser.") \
  X(Day, "Day", "Tag", "Jour", "Día", "Giorno", "Dag") \
  X(Month, "Month", "Monat", "Mois", "Mes", "Mese", "Maand") \
  X(Year, "Year", "Jahr", "Année", "Año", "Anno", "Jaar") \
  X(Hour, "Hour", "Stunde", "Heure", "Hora", "Ora", "Uur") \
  X(Minute, "Minute", "Minute", "Minute", "Minuto", "Minuto", "Minuut") \
  X(On, "On", "An", "Activé", "Activado", "Acceso", "Aan")

enum class S : uint16_t {
#define X(key, ...) key,
  GMZ_TEXTS(X)
#undef X
  COUNT
};

static constexpr uint8_t LANGUAGES = 6;
extern const char *const LANGUAGE_NAMES[LANGUAGES];

void setLanguage(uint8_t language);
const char *T(S key);
