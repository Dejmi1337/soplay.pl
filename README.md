<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:036039b0a7c041336109c1e697d39f1fe108c3958e2e5359675f456d8527999e -->

# SoPlay.pl — lobby i kolejka Minecraft

Sieć składa się z proxy **Velocity 3.5.1**, dwóch lobby i osobnej poczekalni w voidzie na **Paper 1.21.11**. Gracze wchodzą przez Velocity na porcie **25565**. Ten sam plik JAR zawiera oba pluginy: Velocity obsługuje kolejkę i transfery, a Paper generuje mapę lobby, obsługuje NPC i menu oraz chroni poczekalnie.

## Uruchomienie na Linuksie

Wymagane: Java 21, Maven (budowanie), Bash, curl, OpenSSL i narzędzia GNU. Instalator pobiera przypięte wersje silników z PaperMC i sprawdza ich SHA-256. Paper pobiera też przy pierwszym uruchomieniu oficjalny plik serwera Mojang.

```bash
mvn -B verify
cd deploy
bash setup.sh
```

Jeśli masz gotowy JAR, włóż go do `deploy/downloads/soplay-lobby.jar` i uruchom `bash setup.sh` z katalogu `deploy`. Przy budowaniu ze źródeł usuń starszą kopię JAR z `deploy/downloads/`, aby instalator wziął aktualny plik z `target/`.

Przeczytaj [Minecraft EULA](https://aka.ms/MinecraftEULA). Jeśli ją akceptujesz, ustaw `eula=true` w `network/queue/eula.txt`, `network/lobby-1/eula.txt` i `network/lobby-2/eula.txt`. Uruchom każdy proces w osobnej sesji:

```bash
bash start.sh queue
bash start.sh lobby-1
bash start.sh lobby-2
bash start.sh proxy
```

Paper nasłuchuje lokalnie na portach `25569` (kolejka), `25566` i `25567` (lobby). Udostępnij graczom wyłącznie port Velocity. Velocity weryfikuje konta, a Paper przyjmuje dane graczy przez [Velocity Modern Forwarding](https://docs.papermc.io/velocity/player-information-forwarding/). Instalator generuje wspólny sekret. Nie udostępniaj sekretu ani katalogu `network/`. Przy kilku maszynach użyj prywatnej sieci, ogranicz dostęp do portów Paper do hosta proxy i ustaw ten sam sekret na backendach.

### Aktualizacja poprzedniej instalacji

Po wykonaniu `setup.sh` dodaj `queue = "127.0.0.1:25569"` w istniejącej sekcji `[servers]` w `network/proxy/velocity.toml`. Pozostaw `queue` poza listą `try`. Skrypt zachowuje wcześniejszy `velocity.toml`, ustawienia Paper i światy. Plugin buduje nową wyspę w obrębie 16 bloków od środka mapy, z podłogą na Y=80 oraz konstrukcjami na Y=75–86. Zrób kopię świata, jeśli wcześniej korzystałeś z tej przestrzeni. Światy utworzone od zera są w voidzie; istniejące zachowują dotychczasowy teren.

## Serwery gier

W istniejącej sekcji `[servers]` dodaj działający backend gry, np.:

```toml
survival = "127.0.0.1:25570"
```

Skonfiguruj na nim Modern Forwarding. Wpisy gier i kolejki mają pozostać poza `try`, która zawiera wyłącznie lobby. W `network/lobby-1/plugins/SoPlayLobby/config.yml` oraz odpowiednim pliku każdego lobby dopasuj menu do swoich gier:

```yaml
role: lobby
servers:
  survival:
    label: Survival
    icon: GRASS_BLOCK
```

Zrestartuj proxy i lobby. Domyślne przyciski Survival i Minigry to przykłady; dodaj własne backendy lub usuń zbędne wpisy. Każda gra może mieć własną etykietę i ikonę w kompasie. Do pierwszych pięciu gier można też dołączyć przez NPC. Gracz może użyć `/server <nazwa>`; transfer również przejdzie przez kolejkę.

Kolejne lobby można dodać przez `bash setup.sh lobby-3 25568`. Dodaj jego adres do `[servers]` i nazwę do `try`, ustaw EULA i uruchom `bash start.sh lobby-3`.

## Kolejka i wydajność

- Każdy login zaczyna się w voidzie. Gdy jest miejsce, proxy wybiera dostępne lobby o najmniejszej sumie graczy i rozpoczętych połączeń. Po wyborze gry gracz wraca do voidu i widzi w pasku akcji swoją pozycję w kolejce do danego celu. Polecenie `/queue leave` pozwala wrócić do kolejki do lobby przed rozpoczęciem transferu.
- Proxy sprawdza serwery co trzy sekundy i rozsyła graczy w małych partiach. Jeśli backend jest pełny albo nie odpowiada, oczekiwanie trwa do zwolnienia miejsca lub powrotu serwera. Jeśli gra odrzuci wejście z podanym powodem, gracz otrzyma ten komunikat i wróci do kolejki do lobby.
- W `network/proxy/plugins/soplay-lobby/queue.properties` można ustawić tempo wejść (`transfers-per-second`, domyślnie 6) i opcjonalne limity, np. `capacity.survival=80`. Bez nadpisania proxy używa maksymalnej liczby graczy z odpowiedzi na ping; backend musi odpowiadać na ping statusu. Licznik miejsc i kolejka są lokalne dla jednego proxy.
- Lobby ma małą wyspę, kompas, NPC bez AI i jeden animowany scoreboard na instancję. Licznik scoreboardu zmienia się przy wejściu i wyjściu, a animacja działa tylko wtedy, gdy ktoś jest na lobby. Plugin blokuje obrażenia, niszczenie i stawianie bloków, przenoszenie przedmiotów oraz głód. Spadnięcie z wyspy lub platformy kolejki przenosi gracza na spawn.
- Widoczność wynosi 4 chunki, a symulacja 3 chunki. Kolejka ma własny proces Paper i limit 500 połączeń; limit lobby to 100 na proces. To wartości konfiguracyjne. Pamięć można ustawić przez `JAVA_MIN_HEAP` i `JAVA_MAX_HEAP`. Zmierz wydajność z docelową liczbą graczy przed ustaleniem limitów produkcyjnych.

<!-- /coderabbit-ai-generated:v1 -->
