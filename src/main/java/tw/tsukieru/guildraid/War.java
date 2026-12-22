package tw.tsukieru.guildraid;

import java.util.UUID;

public final class War {
    private final UUID id;
    private final UUID first;
    private final UUID second;
    private final long startedAt;
    private final long endsAt;
    private int firstScore;
    private int secondScore;
    private boolean active = true;

    public War(UUID id, UUID first, UUID second, long startedAt, long endsAt) {
        this.id = id;
        this.first = first;
        this.second = second;
        this.startedAt = startedAt;
        this.endsAt = endsAt;
    }
    public UUID id() { return id; }
    public UUID first() { return first; }
    public UUID second() { return second; }
    public long startedAt() { return startedAt; }
    public long endsAt() { return endsAt; }
    public int firstScore() { return firstScore; }
    public int secondScore() { return secondScore; }
    public boolean active() { return active; }
    public void setFirstScore(int value) { firstScore = Math.max(0, value); }
    public void setSecondScore(int value) { secondScore = Math.max(0, value); }
    public void setActive(boolean active) { this.active = active; }
    public boolean contains(UUID guild) { return first.equals(guild) || second.equals(guild); }
    public UUID opponent(UUID guild) { return first.equals(guild) ? second : first; }
    public void score(UUID guild, int points) {
        if (first.equals(guild)) firstScore += points;
        else if (second.equals(guild)) secondScore += points;
    }
    public int scoreOf(UUID guild) { return first.equals(guild) ? firstScore : secondScore; }
    public int enemyScoreOf(UUID guild) { return first.equals(guild) ? secondScore : firstScore; }
    /** 深複製快照（存檔序列化用）。 */
    public War copy() {
        War c = new War(id, first, second, startedAt, endsAt);
        c.firstScore = firstScore; c.secondScore = secondScore; c.active = active;
        return c;
    }
}
