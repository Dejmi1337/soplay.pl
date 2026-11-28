package pl.soplay.paper;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import java.util.stream.IntStream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

final class LobbySidebar {
    private static final String LOGO = "SO PLAY";
    private static final Component[] FRAMES = IntStream.range(0, LOGO.length())
            .mapToObj(frame -> Component.text(LOGO.substring(0, frame), NamedTextColor.DARK_AQUA)
                    .append(Component.text(LOGO.substring(frame, frame + 1), NamedTextColor.WHITE))
                    .append(Component.text(LOGO.substring(frame + 1), NamedTextColor.AQUA))
                    .decorate(TextDecoration.BOLD))
            .toArray(Component[]::new);
    private final Scoreboard board;
    private final Objective objective;
    private final Score population;
    private int frame;

    LobbySidebar(Server server) {
        board = server.getScoreboardManager().getNewScoreboard();
        objective = board.registerNewObjective("soplay", Criteria.DUMMY, FRAMES[0]);
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.numberFormat(NumberFormat.blank());
        line("empty", 4, Component.empty());
        population = line("players", 3, Component.empty());
        line("help", 2, Component.text("Kompas → serwery", NamedTextColor.GRAY));
        line("site", 1, Component.text("soplay.pl", NamedTextColor.AQUA));
    }

    void show(Player player) {
        player.setScoreboard(board);
    }

    void population(int count) {
        population.customName(Component.text("W lobby: ", NamedTextColor.GRAY)
                .append(Component.text(count, NamedTextColor.WHITE)));
    }

    void animate() {
        frame = (frame + 1) % FRAMES.length;
        objective.displayName(FRAMES[frame]);
    }

    private Score line(String key, int order, Component content) {
        var score = objective.getScore(key);
        score.customName(content);
        score.setScore(order);
        return score;
    }
}
