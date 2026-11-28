<!-- coderabbit-ai-generated:v1 -->

# SoPlay.pl — poczekalnie Minecraft

Projekt uruchamia proxy **Velocity 3.5.1** i dwie poczekalnie **Paper 1.21.11**. Gracze łączą się tylko z Velocity na porcie **25565**. Paczka zawiera plugin, skrypty i ustawienia poczekalni; Paper nie wymaga żadnych dodatkowych pluginów.

## Uruchomienie na Linuksie

Wymagane: Java 21, Bash, curl, OpenSSL i narzędzia GNU (`sha256sum`, `sed`). Wersje silników są przypięte. Instalator pobiera brakujące JAR-y z PaperMC i sprawdza ich SHA-256. Paper pobierze też przy pierwszym uruchomieniu oficjalny plik serwera Mojang.

```bash
# Ten krok dotyczy klonu repozytorium. Paczka zawiera już gotowy plugin.
mvn -B verify
cd deploy
bash setup.sh
```

Jeśli pobierasz gotową paczkę ZIP, rozpakuj ją i zacznij od `bash setup.sh` w katalogu `deploy`. Jeśli masz wszystkie trzy opcjonalne części Paper, połóż je obok pliku `setup.sh` i przed instalacją połącz je tak:

```bash
cat paper-1.21.11-132.jar.part-{01,02,03} > downloads/paper.jar
```

Przeczytaj [Minecraft EULA](https://aka.ms/MinecraftEULA). Jeśli ją akceptujesz, ustaw `eula=true` w `network/lobby-1/eula.txt` i `network/lobby-2/eula.txt`. Uruchom każdy proces w osobnej sesji:

```bash
bash start.sh lobby-1
bash start.sh lobby-2
bash start.sh proxy
```

Procesy Paper nasłuchują na `127.0.0.1:25566` i `127.0.0.1:25567`. Udostępnij graczom wyłącznie port Velocity. Velocity weryfikuje konta, a Paper przyjmuje dane graczy przez [Velocity Modern Forwarding](https://docs.papermc.io/velocity/player-information-forwarding/). Instalator generuje wspólny sekret przy pierwszym uruchomieniu; nie udostępniaj go ani katalogu `network/`. Przy rozłożeniu serwerów na kilka maszyn użyj prywatnej sieci, ogranicz regułami zapory dostęp do portów Paper do hosta proxy i skonfiguruj ten sam sekret na wszystkich backendach.

## Dodanie następnej poczekalni i serwerów gier

```bash
bash setup.sh lobby-3 25568
```

Zaakceptuj EULA w nowej instancji i dodaj do istniejącej sekcji `[servers]` w `network/proxy/velocity.toml`:

```toml
lobby-1 = "127.0.0.1:25566"
lobby-2 = "127.0.0.1:25567"
lobby-3 = "127.0.0.1:25568"
try = ["lobby-1", "lobby-2", "lobby-3"]
```

Uruchom `bash start.sh lobby-3` i zrestartuj Velocity, aby zastosować nową pulę. Serwery gier wpisuj w `[servers]` poza listą `try`; Velocity udostępnia graczom polecenie `/server <nazwa>`. W konfiguracji domyślnej gracze mogą też użyć tego polecenia do przejścia między poczekalniami.

## Rozdzielanie graczy i wydajność

- Przy logowaniu Velocity skanuje listę `try` i wybiera dostępną poczekalnię o najmniejszej sumie graczy i rozpoczętych połączeń. Kolejność listy rozstrzyga remisy. Plugin stosuje tę pulę także wtedy, gdy Velocity wybrało serwer wstępnie przez forced host.
- Proxy sprawdza dostępność przez ping Minecrafta co 3 sekundy. Gdy próba wejścia nie powiedzie się przed zalogowaniem do Paper i Velocity może ją ponowić, plugin wybiera następną dostępną poczekalnię bez powtarzania tej samej próby.
- Logowanie nie czeka na ping ani na bazę danych. Liczniki są aktualizowane na podstawie zdarzeń Velocity i obejmują graczy jednego proxy. Kilka równoległych instancji Velocity wymagałoby współdzielenia stanu.
- Poczekalnie mają płaski świat bez struktur, Netheru i Endu, tryb przygodowy, wyłączone PvP i naturalne pojawianie się mobów, z widocznością 4 i symulacją 3 chunków. Limit `max-players` to 100 na instancję. To ustawienie, a nie wynik testu obciążeniowego.
- Domyślne granice pamięci to 256–512 MB dla Velocity i 512 MB–1 GB dla każdego Paper. Zmień je dla pojedynczego procesu np. `JAVA_MIN_HEAP=1G JAVA_MAX_HEAP=2G bash start.sh lobby-1`. Dobierz pamięć i liczbę graczy po pomiarach na docelowym sprzęcie.
