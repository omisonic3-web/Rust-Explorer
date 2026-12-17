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

## Principiu de UX: ce să păstrezi la vedere

* **În *top bar* / *bottom action bar***: doar acțiunile frecvente (ex. *Search*, *View/Sort*, *New folder*, iar în mod selecție: *Move*, *Copy*, *Delete*, *Share*).
* **În meniul overflow (`⋮`) sau *bottom sheet* contextual**: acțiunile mai rare (*Properties*, *Compress/Extract*, *Pin*, *Open with…*).