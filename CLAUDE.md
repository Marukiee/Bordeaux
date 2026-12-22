# Bordeaux, working notes

Vaste afspraken voor dit project. Lees dit voordat je iets aanpast.

## Wat dit is

Android-app voor Mark's Oppo Find X9 Ultra (Android 17 volgens Mark op 2026-12-19, ColorOS). Zet een (witte) rand om Ultra HDR-foto's, los of in een batch,
en knipt panorama's in gelijke slides voor een Instagram-carrousel, **zonder de gain map kwijt te raken**. Werktitel was "Rand";
Mark koos Bordeaux (2026-12-18).

Buiten scope: cloud, login, advertenties, AI-functies, iOS, video, Play Store. Het enige netwerkverkeer is de update-check en download
van GitHub Releases.

## Schrijfstijl (zelfde als Tandem, Keeper en MarkMaaktAI)

- **Nooit em-dashes** (`—`), ook geen en-dash als koppelteken. Overal: code, comments, commits, README, UI-teksten, chat.
- Geen AI-riedels. Kort houden. Comments leggen uit **waarom**, niet wat.
- UI in het Engels (`values`) en Nederlands (`values-nl`), elke nieuwe string in beide. De app **volgt de taal van de telefoon**
  (anders dan Keeper, dat standaard Engels is); in Instellingen en in Android's app-taalkeuze is een andere te kiezen (`AppLanguage`).

## Designtaal

Overgenomen uit Keeper (branch `claude/nachtreview-2026-12-17`, de nieuwste stand op 2026-12-18), die het weer uit Tandem en
MarkMaaktAI heeft. De regels staan in `MarkMaaktAI/CLAUDE.md` ("Designtaal", "Design en animatie"); Mark heeft ze bevestigd.
**Kleuren en navigatiebalk komen uit MarkMySteps** (Mark, 2026-12-18): `apps/android-native`, `HomeNew.kt` (`LightScheme`,
`DarkScheme`, `Toolbar`) en de regels in `docs/DESIGN.md`.

- Google Sans Flex (`res/font/gflex_variable.ttf`) met ROND 100, nooit het systeemlettertype.
- Iconen: Material Symbols Rounded als vector drawables (`sym_*.xml`) via `BordeauxIcons`, nooit `Icons.Rounded`. Nieuwe icoon:
  `google/material-design-icons`, pad `symbols/android/<naam>/materialsymbolsrounded/`.
- Kleuren: MarkMySteps' schema's één op één (`ui/theme/Color.kt`): warm papier, inkt in grijsblauw, oranje als enige accent, een
  gewone donkere modus (geen OLED-zwart). Instelling: licht/donker en "Accent van je achtergrond" (alleen het accent wisselt).
  `MaterialExpressiveTheme` met `MotionScheme.expressive()`, material3 1.5.0-alpha17 zoals MarkMySteps.
- De tweede knop is beige (`surfaceContainerHigh`) met grijsblauwe tekst, nooit bleek perzik.
- Gegroepeerde slabs (24 dp buiten, 4 dp binnen, 2 dp ertussen), geen scheidingslijnen.
- Alles beweegt via `BordeauxMotion` (springs voor positie en grootte, tweens voor kleur en opacity). `bouncyClickable` (0.96) overal.
- Laden is `PillSpinner`, nooit `CircularProgressIndicator`. Fouten in `BordeauxDialog`, nooit Material's AlertDialog.
- Navigatie: de zwevende toolbar van MarkMySteps (`FloatingNavBar`): lichte capsule met zachte schaduw, de open tab groeit uit
  tot een oranje pil met naam, geen ripple. Keuzes: één bewegende pill (`SegmentedPillRow`). Knoppen in een rij in dezelfde 44 dp-box.
- Icoon: zelfde opbouw als Keeper (verloop, schuine kaart erachter, zachte schaduw); motief een foto met dikke witte rand op wijnrood.

## Techniek

- Package `nl.markmaaktmedia.bordeaux` (debug: `….debug`), minSdk 34 (Gainmap), compileSdk 36. Geen native code, dus geen ABI-filter:
  dezelfde debug-APK draait op de x86_64-emulator in CI en op de telefoon.
- Kotlin, Compose, Material 3, één activity. Versies uit de catalogus van Keeper (AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.12.01).
- `android/markupdate/` is de **gedeelde updater van al Marks apps**, een kopie uit Keeper (`BRON` noemt de commit). **Nooit hier
  aanpassen**: wijzigen in Keeper en syncen (zie `markupdate/README.md`).
- Foto's via een **eigen fotokiezer** (Mark, 2026-12-19: echte verhoudingen en favorieten, de Photo Picker toont alleen
  vierkantjes). `photo/Gallery.kt` leest MediaStore met `READ_MEDIA_IMAGES` (of de gedeeltelijke toegang van Android 14);
  favorieten via `QUERY_ARG_MATCH_FAVORITE = MATCH_ONLY`. Of een galerij-app (ColorOS Foto's, Immich) zijn favorieten in
  MediaStore zet, staat nergens: Immich leest `IS_FAVORITE` alleen bij uploaden. Daarom kan Bordeaux ook foto's **ontvangen
  via Delen**. Android's Photo Picker blijft als uitweg. Uitvoer via MediaStore naar `Pictures/Bordeaux`.

## Waar deze sessies draaien

Niet op Mark's Mac maar in een cloud-container (Linux x86_64, geen KVM, dus geen emulator). Mark stuurt vanaf zijn telefoon.
- Bouwen en unit-tests hier: Android SDK in `/home/user/android-sdk` (de omgeving "Bordeaux" staat `dl.google.com` toe).
- Emulator-tests draaien in GitHub Actions (`ci.yml`, job "Emulator tests", API 35 x86_64). Een mislukte test staat als annotatie
  op de run (`.github/scripts/junit-annotations.py`). Volgen met `gh api repos/Marukiee/Bordeaux/actions/runs`.
- De proxy van de container staat de GitHub-API voor Actions-secrets niet toe: geheimen zet Mark zelf in de webinterface.
- Een push start CI vanzelf (de allereerste push deed dat niet). Met de hand kan ook:
  `gh api -X POST repos/Marukiee/Bordeaux/actions/workflows/ci.yml/dispatches -f ref=<branch>`. Een release zonder tag-push:
  `.../release.yml/dispatches -f ref=<branch> -f inputs[tag]=vX.Y.Z -F inputs[publish]=true` (met `false` alleen een testbuild).
- Schermafbeeldingen zonder emulator: `./gradlew :app:testDebugUnitTest -Pscreenshots` (Robolectric + Roborazzi), PNG's in
  `app/build/outputs/roborazzi/`. Zonder die vlag slaan de gewone tests ze over. Robolectric haalt grote jars van Maven Central, dat
  doorverwijst naar een mirror die de proxy weigert; in de container zet `~/.gradle/init.d/central-mirror.gradle` mavenCentral om
  naar `maven-central.storage-download.googleapis.com/maven2/` (Google's kopie). Dat bestand staat niet in de repo: opnieuw maken
  in een nieuwe container.
- De emulator laat geen HDR zien. HDR wordt in code bewezen (tests en de HDR ✓-controle); de visuele controle doet Mark op de telefoon.
- Robolectric schrijft geen gain map (`Bitmap.compress` laat hem weg), dus alles met gain maps test je op de emulator
  (`androidTest`, o.a. `BorderExportTest`). Unit-tests alleen voor rekenwerk en bytes (`GainmapMath`, `BorderLayout`, `JpegEdit`).

## HDR-pijplijn (vastgelegd na controle in de bronnen)

- Neutrale gain map-waarde per kanaal: `G = pow(t, 1/gamma)` met `t = -ln(ratioMin) / (ln(ratioMax) - ln(ratioMin))`.
  Android's `Gainmap.gamma` is de decode-exponent (Skia `SkXmp.cpp` zet `1/gamma` uit de XMP om). `GainmapMath.neutralByte`
  kiest de byte die het dichtst bij boost 1,0 uitkomt.
- **HDR-sterkte** (per foto, standaard in Instellingen, Mark 2026-12-19, zoals Keeper): alle gains in stops keer de
  sterkte, dus `ratioMin/ratioMax` tot de macht s en `epsilonHdr` schuift naar `epsilonSdr` (Keepers `GainMapMeta.scaled`).
  De pixels van de gain map en de display-ratio's blijven. De neutrale byte verandert daardoor niet. 0% is gewoon SDR.
- **Felheid van de rand** (`BorderLook.glow`, per foto, standaard 0%): de rand krijgt `glow` keer de stops van `ratioMax`
  (`GainmapMath.glowByte`; 0 is de neutrale byte, 100% is 255). Reden: naast HDR-hoge lichten oogt SDR-wit grijs.
  `ExportCheck` vergelijkt de rand met de gekozen byte. Het voorbeeld tekent de rand als klein wit vlak met diezelfde
  gain map (`HdrPreview.border`). Schuiven in stappen van 2% (Mark wilde fijner dan 5%).
- **Onder 0%** (tot `BorderLook.MIN_GLOW`, -50%) is de rand in HDR donkerder dan wit: `-glow` keer de stops van
  `ratioMax` eronder. Een Oppo-map begint op 0 stops en kan niet lager, dus `GainmapMath.ratioMinFor` verlaagt de
  ratioMin van de uitvoer en `remap` schuift de bytes van de foto mee, zodat de foto dezelfde boost houdt. Met de
  HDR-sterkte schaalt het dimmen mee, net als de felheid. **Instagram negeert dit**: geopend is het wit van een HDR-post
  daar altijd feller dan dat van een SDR-post, wat de map onder wit ook zegt (Mark, 2026-12-21, met een testkaart van
  0% tot -44%: alle vlakken even fel). Dat valt vanuit het bestand niet op te lossen.
- **Grid zonder HDR** (`ExportSettings.gridSdr`, in de app standaard aan, Mark 2026-12-21): Instagram toont een post
  als SDR in het profielgrid zodra de gain map een stop of meer onder wit reikt, en HDR als je hem opent (-44% en -50%
  deden dat, -20% niet). Bordeaux zet de ratioMin van het bestand op `GainmapMath.GRID_FLOOR_STOPS` (-1,25 stops, na
  de HDR-sterkte: `gridFloor`) en schuift de bytes mee zoals hierboven; de rand blijft op boost 1,0, de foto verandert
  niet. Of de vloer alleen genoeg is, of dat Instagram ook pixels onder wit wil zien, moet Mark nog bevestigen; zo niet,
  dan geeft Felheid -50% hetzelfde grid.
- **Canvas op een raster van 16** (Mark, 2026-12-22: grijze streep onderaan in de Oppo-galerij). Sinds de gridvloer is
  gain map-byte 0 niet neutraal maar -1,25 stops. Een decoder die de foto naar boven en de map naar beneden afrondt (op
  1/2, 1/4, 1/8 of in tegels, zie het commentaar in AOSP's `BitmapRegionDecoder.cpp`) laat de laatste rij van de map
  leeg, dus 0: een grijze lijn. Daarom zijn de zijden van een canvas met rand een veelvoud van 16 (`BorderLayout.onGrid`)
  en is de map precies de helft of een kwart (`BorderRenderer.gainmap`); de extra pixels gaan naar de rand, verdeeld op
  hele gain map-pixels. Dat dit de streep echt wegneemt, moet Mark nog bevestigen.
- Skia's Ultra HDR-encoder zet een eigen mini-Exif (alleen de Exif-versie) in elk beeld en de MPF vlak voor de scan.
  `JpegEdit.putExif` vervangt die Exif door die van de foto en past de MPF-lengte (en zo nodig offsets) aan.
- Locatie blijft standaard in het bestand ("Locatie weghalen" staat uit, Mark 2026-12-19). MediaStore en de Photo Picker
  halen de GPS eruit; via de eigen kiezer leest `ExifCopy` de originele bytes (`MediaStore.setRequireOriginal`, met
  `ACCESS_MEDIA_LOCATION`, zie de gids "Access media files from shared storage"). Zonder dat recht valt hij terug op de
  gewone URI, dus zonder locatie.
- **Verkleinen nooit met `ImageDecoder.setTargetSize`**: bij een factor anders dan 2, 4 of 8 slaat Skia (`SkSampledCodec`)
  hele rijen en kolommen over, alleen 2/4/8 doet libjpeg met middeling in de DCT. Een 50 MP-foto naar 1080 is factor 7:
  stroomkabels werden stippellijnen (Mark, 2026-12-19). `Resample` decodeert op de dichtstbijzijnde 1/2, 1/4 of 1/8 en
  verkleint de rest zelf: halveren (2x2-gemiddelde), de laatste stap via twee keer de doelmaat en nog eens halveren. De
  gain map gaat dezelfde weg. Getest in `ResampleTest` en op de emulator in `BorderExportTest.thinLinesStayWhole`.
- **Exporteren op eigen grootte** (Mark, 2026-12-21): geen keuze "Instagram" (1080 breed) meer. Posts werden scherper
  als Instagram een groot bestand zelf verkleinde. Een losse foto blijft op zijn eigen maat (tot `MAX_EDGE`), in het
  gekozen formaat; alleen carrouselslides zijn 1080 breed (`instagramCanvas`), daar moeten de naden op de pixel kloppen.
- Randbreedte is een fractie van de korte kant van het canvas. Standaard 2,5%: 27 van 1080 px opzij, zoals Mark's eigen
  posts (2026-12-19). De schuif stopt op `BorderLayout.WIDTH_STOPS` (halve procenten tot 4%).

## Signing en updates

Bijwerken zonder verwijderen werkt alleen als elke build met dezelfde sleutel is ondertekend.
- Release-sleutel `bordeaux-release.jks`, alias `bordeaux`, PKCS12, RSA 4096, 100 jaar. Gemaakt op 2026-12-18 met
  `scripts/android-keystore.sh` in de cloud-container; Mark kreeg de `.jks` en het wachtwoord als bestand en bewaart de back-up.
  **Die sleutel nooit kwijtraken.**
- GitHub-secrets: `ANDROID_KEYSTORE_B64` en `ANDROID_KEYSTORE_PASSWORD` (alias en sleutelwachtwoord vallen terug op `bordeaux` en
  het storewachtwoord). Op de Mac kan `scripts/setup-secrets.sh` ze opnieuw zetten.
- SHA-256 van het certificaat (ook in `release.yml`, de workflow controleert erop):
  `B1:BA:55:D0:C4:78:38:40:AB:6F:D8:83:14:5A:6C:72:87:7A:FC:B2:7F:12:E9:79:F0:6A:86:7F:CB:CD:4F:6A`
- Repo is **publiek**, anders geeft de GitHub-API 404 en werkt de update-check niet zonder token.

## Releasen

- Alles groen, dan pas taggen (`vX.Y.Z`). Versie komt uit de tag; versionCode = major×10000 + minor×100 + patch.
- Releasetekst: `.github/release-notes/<tag>.md` (Engels eerst, dan Nederlands; de updatekaart toont twee korte regels).
- Na het pushen van een tag: run afwachten en controleren dat de release met `Bordeaux.apk` en `.sha256` er echt staat.
- **Nooit `git add -A` met half af werk.** Voor elke commit `git status` bekijken; nooit sleutels, `local.properties` of `samples/`.

## Mijlpalen

1. Repo, project, signing, release-workflow, updater; fotokiezer en voorbeeld met HDR-badge. Release v0.1.0.
2. HDR-randpijplijn voor één foto, met controle en tests.
3. Batch, formaten, Instagram-preset, delen.
4. Panorama naar carrousel met pager-voorbeeld.
5. Afwerking, instellingen, uploadtips, testkit.

## Stand

- 2026-12-18: mijlpaal 1 gebouwd. Mijlpaal 2 (rand om één foto, HDR-controle, Exif, Exporteren in Instellingen) gebouwd;
  release wacht op de signing-secrets (zet Mark zelf).
- 2026-12-18: mijlpaal 3 met de carrousel erin (Mark wilde een panorama in slides kunnen knippen): formaten, batch ("Alles
  opslaan"), delen, panorama naar 2 tot 20 slides (hele foto of vullen, doorlopend of eigen rand), pager-voorbeeld. Eén canvas
  per slide met een venster (`Placement.window`); de gain map wordt langs dezelfde lijnen gesneden (`CarouselExportTest`).
- 2026-12-19: eigen fotokiezer (rijen in echte verhouding, volgorde van tikken), delen naar Bordeaux, rand standaard 2,5%.
  Tabs Alles (standaard), Favorieten, Camera, Keeper (Mark). Keeper is Marks andere app; de tab toont zijn uitvoermap
  `Pictures/Keeper/` (Keepers standaard, zijn instelling is hier niet te zien). Keeper leest ook de hartjes van de
  Oppo-galerij uit `IS_FAVORITE`, dus die galerij zet ze daar waarschijnlijk. De breedte staat sinds die dag onder de
  sleutel `border_width`, zodat Marks oude 2% van een testbuild niet bleef staan. `GalleryTest` controleert draaiing,
  favorieten, de Camera- en de Keeper-map op de emulator.
- 2026-12-19: de galerij is het Foto's-tabblad zelf (Mark: niet eerst op "Kies foto's" tikken). Wat daar gekozen is, is
  de strip van de editor (`PhotosState.chosen`, in tikvolgorde, ook als het inlezen in een andere volgorde klaar is); de
  editor ligt eroverheen en de terugpijl, de systeem-terugknop en de + gaan terug naar de galerij. Zonder foto's in de strip
  komt de galerij vanzelf terug. HDR staat als tekst op de strip en onder het voorbeeld, niet meer als pil.
- 2026-12-19: HDR-sterkte en felheid van de rand per foto, met de standaard in Instellingen, Export. Wijkt een foto af,
  dan staat er "Standaard X%" naast de schuif, en een tik zet hem terug. De oude schakelaar "Felle rand" (`bright_border`)
  telt als 100% tot er een eigen standaard is opgeslagen.
- 2026-12-19: Mark wil al zijn favorieten een voor een bewerken. Een tik in de galerij opent de editor op die foto met
  de rest van het tabblad in de strip (`PhotosState.folder`, alleen de foto op het scherm wordt ingelezen); lang drukken
  begint met kiezen, en "Verder" opent de keuze met "Alle opslaan" (`batch`). Wat per foto is ingesteld (HDR, felheid,
  slides) staat in `filesDir/edits.json` (`PhotoEditStore`, op uri). Na opslaan krijgt de foto een vinkje zolang
  `ExportMark` (alles wat het bestand bepaalt) gelijk is; een andere instelling haalt het weg. Het tabblad waarop de
  galerij opent staat in Instellingen, Galerij (`gallery_start`). Terugvegen gaat zoals in MarkMySteps (`SlideHost`,
  overgenomen uit diens `SettingsForms.kt`): de editor en de instellingenpagina's volgen de duim. Carrousel begint op 2
  slides. Crash bij snel aan-uit tikken: de veer van de marge schoot onder nul, nu begrensd op 0.
- 2026-12-21: review door een tweede model en een testagent (Mark vroeg het), alles gerepareerd. De instellingen per foto
  staan nu één keer per proces in `Graph.edits` (`PhotoEdits`): delen opent een tweede venster met een eigen view model,
  en met elk een kopie wiste de laatste schrijver de vinkjes van de ander. Gedeelde URI's (niet `media`) gaan niet in
  het bestand. Een export met een probleem in de controle krijgt geen vinkje. Galerijcellen dragen `key(uri)` (anders
  bleef een oude miniatuur staan), een tik vlak na het wisselen van tabblad wacht op de nieuwe lijst, foto's zonder
  Exif-datum sorteren op hun bestandsdatum. De randcontrole leest de breedste band, en bij 2,5% (5 tot 7 gain map-pixels)
  het gemiddelde van het hele vierkant rand in een hoek (`ExportCheck.borderValue`): één pixel daar kan door JPEG 6 of
  meer verschuiven, het gemiddelde bleef binnen 1,5 (nagebootst met libjpeg). Een gain map in kleur vergelijkt hij op
  helderheid, want JPEG bewaart kleur op halve maat en een bonte foto kleurt de dunne rand bij (`ExportCheck.mismatch`).
  Een geannuleerde Photo Picker opent de editor niet meer; Wissen tijdens "Alle opslaan" laat die afmaken zonder tweede
  export ernaast. Terug laat eerst de keuze los. Uit de testronde:
  carrouselfoto's zijn een veelvoud van 4 breed (anders sloeg een naad soms een gain map-kolom over), een heel lange
  foto op Instagram-formaat valt terug op Full (max. `MAX_EDGE`), Fill van een panorama boven 30:1 blijft binnen het
  geheugenbudget, `edits.json` verliest bij één kapot item alleen dat item. De sweep- en randgeval-tests van die ronde
  staan in de suite (`LayoutSweepTest`, `JpegEditEdgeTest`, `GainmapInMemoryTest`, `ReviewFindingsTest` en meer).
- 2026-12-21 (avond): een tik op een balletfoto in de galerij opende een panorama (Mark). Android's miniatuur van dat
  panorama was de balletfoto, in de vorm van het panorama: een oude uit Android's cache, of een die het bestand in zijn
  Exif meedraagt. Galerij en strip vergelijken nu de vorm van de miniatuur met de foto (`Thumbs.sameShape`) en lezen bij
  verschil de foto zelf (`MediaThumbs.own`); `GalleryTest.aThumbnailOfAnotherPhotoIsNotShown` legt het vast. De updater
  komt van Keeper-branch `claude/markupdate-controles` (som ook bij hergebruik, status van de `.sha256`, te vaak
  gevraagd), en Bordeaux vraagt toestemming voor meldingen zodra een update begint (`AppRoot`): de updater meldt het
  als Android de installatie wil bevestigen terwijl Bordeaux niet voorin staat.
- 2026-12-21 (avond): de rand van een Bordeaux-post gloeide op Instagram feller dan de SDR-posts. Uitgezocht met
  Felheid onder 0% en een testkaart (vlakken van 0% tot -44%, weer weggehaald): geopend toont Instagram HDR-wit altijd
  feller, maar een map die een stop onder wit reikt maakt de post SDR in het grid. Dat is wat Mark wil; zie "Grid
  zonder HDR" in de HDR-pijplijn. Kaarten zonder Exif of met een vlak op de volle boost kwamen niet als HDR door.
- Robolectric houdt gain maps wel in het geheugen met `@Config(sdk = [34])`; alleen `Gainmap(Gainmap, Bitmap)` (vanaf 35
  in `copyMetadata`) faalt daar. `BorderRenderer.render` en `Resample.to` zijn dus met gain map te unit-testen; comprimeren
  en decoderen nog steeds alleen op de emulator.
