# Checklist de Accesibilitate Compose și Controale Media — FileExplorer

Listă punctuală de verificare pentru accesibilitate în **Jetpack Compose** și controalele media (`Media3 ExoPlayer`, imagini, text viewer, TalkBack și `fontScale`).

---

## 1. TalkBack și semantică Compose

- [ ] **Fiecare control interactiv are `contentDescription` clar și specific:**
  - Butoanele din top bar / bottom bar, *Search clear*, *Undo* și controalele din *Conflict sheet* descriu **acțiunea**, nu doar numele pictogramei (ex. *„Șterge textul de căutare”*, *„Anulează mutarea”*, *„Păstrează ambele fișiere”*).
  - Pictogramele pur decorative sau iconițele care dublează un text vizibil lângă ele au `contentDescription = null` (sau sunt marcate corespunzător), ca să nu dubleze citirea în TalkBack.
- [ ] **Ținte tactile de minimum 48dp × 48dp:**
  - Orice buton mic (ex. icon-button în bară, buton de închidere în viewer, buton *clear* în câmpul de căutare) are o zonă de atingere de cel puțin **48dp** pe lățime și înălțime (folosind padding/dimensiuni minime adecvate, fără să înghesui elementele).
- [ ] **Gruparea semantică (`mergeDescendants` / `clearAndSetSemantics`) este controlată:**
  - Pe cardurile/rândurile de fișiere, informațiile esențiale (nume, tip/mărime, dată/status) se citesc într-o ordine logică, iar acțiunile secundare (ex. meniul contextual sau acțiunea rapidă) rămân ușor accesibile separat, fără să fie „înghițite” sau citite de două ori.
- [ ] **Stările și anunțurile dinamice sunt comunicate:**
  - Stările de încărcare (*„Se încarcă…”*, *„Se analizează…”*), erorile cu *„Try again”* și modificările de stare (ex. *„Sortat după nume”*, *„Mod selectare activat”*, *„Motorul Rust activat”*) sunt expuse semantic, nu doar schimbă culoarea sau o iconiță.
- [ ] **Ordinea focus-ului și *predictive back*:**
  - Cu TalkBack pornit sau navigare prin focus/tastatură, ordinea de parcurgere urmează fluxul vizual (sus → jos, stânga → dreapta), iar *predictive back* închide curat viewer-ul, sheet-ul sau modurile temporare fără să piardă focus-ul sau starea ecranului anterior.

---

## 2. Controale media (Media3 ExoPlayer)

- [ ] **Butoanele de transport au etichete dinamice de stare:**
  - Butonul Play/Pause își schimbă eticheta în funcție de stare (*„Redă”* când e pe pauză, *„Pune pe pauză”* când rulează), la fel și *Mute / Unmute*, *Fullscreen / Exit fullscreen* și *Seek forward / Seek backward* (ex. *„Derulează înainte 10 secunde”*).
- [ ] **Slider-ul de poziție (seekbar) este accesibil:**
  - Bara de progres/derulare este interactivă și anunță poziția curentă / procentul sau timpul, permițând ajustarea și prin gesturi/focus, nu doar prin atingere fină pe o linie subțire.
- [ ] **Controalele peste video rămân vizibile și lizibile:**
  - La atingerea ecranului sau la focalizarea unui control cu TalkBack, controalele apar și nu se ascund brusc în timp ce utilizatorul navighează cu screen reader-ul peste ele.
  - Un *scrim* semitransparent (întunecat) în spatele butoanelor și al timpului păstrează contrastul ridicat indiferent dacă cadrul video este alb strălucitor sau negru.
- [ ] **Subtitrări și audio:**
  - Dacă fișierul video are piste audio sau subtitrări, verifică că selectorul de piste/subtitrări este accesibil din controale și că subtitrările nu se suprapun peste controalele afișate.

---

## 3. Viewer de imagini

- [ ] **Descriere utilă, nu doar „Imagine”:**
  - Imaginea afișată are un `contentDescription` care include numele fișierului sau contextul relevant (ex. *„Imagine: vacanta_munte.jpg”*), în loc de o etichetă goală sau generică.
- [ ] **Zoom, pan și tranziții:**
  - Când imaginea este mărită (*zoom*), gesturile de *pan* nu blochează ieșirea sau controalele și nu lasă butoanele din colțuri inaccesibile.
  - Tranzițiile de *cross-fade* / *slide* între fișiere media nu lasă elemente invizibile sau *off-screen* să primească focus-ul TalkBack înainte să intre în cadru.

---

## 4. Text editor / viewer

- [ ] **Conținut și controale separate clar:**
  - Zona de text (fie că este *read-only* sau editabilă, cu limita de 5 MB și fallback UTF-8 / ISO-8859-1) este clar distinctă de controalele de *Save*, *Undo/Redo* sau *Wrap/Encoding* (dacă există).
  - Mesajele de avertisment (ex. fișier mare, encodare fallback sau eroare la *atomic save*) sunt vizibile și lizibile, nu doar într-un toast efemer greu de prins cu TalkBack.
- [ ] **Câmpul de text la `fontScale` mare:**
  - Verifică că editorul/viewer-ul de text nu își pierde spațiul util din cauza barelor fixe de sus/jos când `fontScale` este mare.

---

## 5. `fontScale` (1.5× – 2.0×) și `displaySize`

- [ ] **Fără trunchieri periculoase sau suprapuneri:**
  - Testează fiecare ecran major cu `fontScale` la **1.5×** și **2.0×** (și *display size* mărit).
  - Etichetele de sub iconițe, titlurile de ecran, *item count*-ul de sub titlu și butoanele din *Conflict sheet* / *Settings* nu se taie în jumătate și nu se calcă peste alte elemente.
- [ ] **Layout-uri flexibile, nu înălțimi fixe:**
  - Evită înălțimile fixe (`height(...)`) pe rânduri, carduri sau dialoguri care conțin text; folosește `heightIn(min = ...)` și `wrapContentHeight()` / scroll acolo unde conținutul crește odată cu fontul.
- [ ] **Rândurile de fișiere în listă vs. grid:**
  - În *grid* la `fontScale` mare, verifică că numele fișierului și metadatele nu se comprimă într-o fâșie ilizibilă — dacă e cazul, păstrează un număr rezonabil de coloane sau un layout adaptiv.

---

## Ordinea rapidă de testare pe telefon/emulator

1. Pornește **TalkBack** și parcurge *Browser* → *Media viewer* (video + imagine) → *Text viewer* → *Conflict dialog*.
2. Schimbă `fontScale` la **1.8×–2.0×** în setările de accesibilitate și verifică aceleași ecrane pentru suprapuneri și butoane tăiate.
3. Testează atât pe **Light theme**, cât și pe **Dark theme** pe fișiere deschise la culoare și întunecate.