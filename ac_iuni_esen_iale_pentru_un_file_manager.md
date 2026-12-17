# Acțiuni esențiale pentru un File Manager — FileExplorer

Un file manager modern trebuie să acopere **navigarea, operațiile de bază pe fișiere/foldere, gestionarea selecției, căutarea/organizarea, preview-ul/deschiderea și integrarea cu sistemul sau rețeaua** — fără să aglomereze interfața la fiecare pas.

## 1. Operații de bază pe fișiere și foldere

* **Deschide / rulează cu…** (*Open / Open with…*): deschidere în viewer-ul integrat sau alegerea aplicației externe (`Intent.ACTION_VIEW` / chooser).
* **Creează folder nou** (*New folder*): cu validare de nume și prevenirea coliziunilor.
* **Redenumește** (*Rename*): simplu pentru un element sau **batch rename** (cu reguli și preview) pentru mai multe.
* **Copiază** (*Copy*) și **Mută** (*Move*): cu gestionarea conflictelor (*Skip / Replace / Keep both / Apply to all*) și feedback de progres / anulare (*Undo* acolo unde este posibil).
* **Șterge** (*Delete*) / **Mută la Coș** (*Move to Trash*): ștergere reversibilă în Trash (cu *Undo* și restaurare) versus ștergere permanentă.

## 2. Selecție multiplă și acțiuni în lot (*Batch actions*)

* **Selectare multiplă** (*Multi-select*, *Select all*, *Deselect*): activată prin *long-press* sau buton dedicat.
* **Acțiuni pe selecție**: *Copy*, *Move*, *Delete / Move to Trash*, *Share*, *Compress / Extract*, *Add to Favorites*, *Details / Properties*.

## 3. Vizualizare, sortare și organizare

* **Mod de afișare**: *List* vs. *Grid* (ideal salvat per folder).
* **Sortare**: după nume, dată de modificare, dimensiune, tip/extensie (ascendent / descendent).
* **Filtrare și căutare**: căutare rapidă în folderul curent sau globală, eventual filtrare după tip (*Imagini, Video, Audio, Documente, Arhive*).
* **Favorite / Pin** (*Star / Pin folder*): acces rapid la folderele folosite des.

## 4. Arhive și transfer / partajare

* **Arhive**: *Extract here / Extract to…* și *Compress to ZIP* (cu protecție împotriva *zip-slip* și curățarea fișierelor parțiale la eroare).
* **Partajare** (*Share*): trimitere prin *Share sheet* (cu `FileProvider` / URI securizat).
* **Detalii / Proprietăți** (*Details / Info*): cale completă, dimensiune, dată, tip MIME, hash/checksum (dacă e util).

## 5. Stocare externă, rețea și utilitare (specifice unui manager avansat)

* **Coș de reciclare (*Trash*)**: *Restore*, *Delete permanently*, *Empty trash*.
* **Servere de rețea / Cloud** (*WebDAV, SMB, FTP/SFTP*): *Connect / Add server*, *Upload*, *Download*, *Copy/Move* între local și server.
* **Analiză spațiu și duplicate**: *Storage insights / breakdown* și *Find duplicates*.

## 6. Bara de acțiuni în mod selecție multiplă (*Bottom Action Bar*)

Când utilizatorul are unul sau mai multe elemente selectate, afișează o bară inferioară dedicată (cu `navigationBarsPadding()` și ținte tactile de minimum **48dp**):

### Top bar în mod selecție
* **Închidere / Ieșire** (`✕`) din modul selecție.
* **Contor** clar: ex. `3 selectate`.
* **Select all / Invert selection** (în dreapta).

### Acțiuni vizibile în Bottom Action Bar (ordine recomandată)
1. **Copy** (*Copiază*)
2. **Move** (*Mută*)
3. **Share** (*Partajează*) — dezactivat/ascuns dacă selecția conține doar foldere ne-arhivate
4. **Delete / Trash** (*Șterge / Mută la Coș*)
5. **More (`⋮`)** — pentru acțiunile secundare în lot

### Acțiuni din meniul `⋮` (în lot)
* **Compress to ZIP** (*Arhivează*)
* **Batch Rename** (dacă sunt ≥ 2 elemente)
* **Add to Favorites / Pin** (dacă toate elementele sunt foldere)
* **Details / Properties** (dimensiune totală, număr fișiere/foldere)

## 7. Meniul contextual (fișier vs. folder vs. arhivă)

Acțiunile din meniul contextual (apărut la tap pe `⋮` sau în *bottom sheet*) trebuie adaptate tipului de element, astfel încât utilizatorul să nu vadă opțiuni irelevante.

### Pentru un fișier obișnuit
* **Open** (*Deschide*) / **Open with…** (*Deschide cu…*)
* **Share** (*Partajează*)
* **Rename** (*Redenumește*)
* **Copy** / **Move**
* **Compress to ZIP** (*Arhivează*)
* **Delete / Move to Trash**
* **Details / Properties** (cale, dimensiune, MIME, dată, hash/checksum opțional)

### Pentru un folder
* **Open** (*Deschide*)
* **Pin / Add to Favorites** (*Fixează / Favorite*)
* **Rename** (*Redenumește*)
* **Copy** / **Move**
* **Compress to ZIP** (*Arhivează*)
* **Delete / Move to Trash**
* **Details / Properties** (conținut, număr de elemente, dimensiune totală)

### Pentru o arhivă (`.zip`, `.7z`, `.tar`, `.tar.gz`, `.gz`, `.rar`)
* **Extract here** (*Extrage aici*)
* **Extract to…** (*Extrage în folder…*)
* **Open / Browse archive** (*Răsfoiește conținutul* în viewer-ul de arhive)
* **Share** (*Partajează*)
* **Rename** (*Redenumește*)
* **Copy** / **Move**
* **Delete / Move to Trash**
* **Details / Properties** (dimensiune arhivă, format; mențiune clară că **RAR este extract-only**)

## Principiu de UX: ce să păstrezi la vedere

* **În *top bar* / *bottom action bar***: doar acțiunile frecvente (ex. *Search*, *View/Sort*, *New folder*, iar în mod selecție: *Copy*, *Move*, *Share*, *Delete*).
* **În meniul overflow (`⋮`) sau *bottom sheet* contextual**: acțiunile mai rare (*Properties*, *Compress/Extract*, *Pin*, *Open with…*, *Batch Rename*).