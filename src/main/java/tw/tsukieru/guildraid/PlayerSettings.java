package tw.tsukieru.guildraid;

import java.util.UUID;

/** 個人設定：公會聊天模式、接受邀請、訊息通知。 */
public final class PlayerSettings {
    private final UUID playerId;
    private volatile boolean guildChat;
    private volatile boolean acceptInvites = true;
    private volatile boolean notifications = true;

    public PlayerSettings(UUID playerId) { this.playerId = playerId; }
    public UUID playerId() { return playerId; }
    public boolean guildChat() { return guildChat; }
    public boolean acceptInvites() { return acceptInvites; }
    public boolean notifications() { return notifications; }
    public void setGuildChat(boolean v) { this.guildChat = v; }
    public void setAcceptInvites(boolean v) { this.acceptInvites = v; }
    public void setNotifications(boolean v) { this.notifications = v; }
    /** 深複製快照（存檔序列化用）。 */
    public PlayerSettings copy() {
        PlayerSettings c = new PlayerSettings(playerId);
        c.guildChat = guildChat; c.acceptInvites = acceptInvites; c.notifications = notifications;
        return c;
    }
}
