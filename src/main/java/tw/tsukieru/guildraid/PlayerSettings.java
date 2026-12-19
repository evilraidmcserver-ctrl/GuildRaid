package tw.tsukieru.guildraid;

import java.util.UUID;

/** 個人設定（2.2.0）：公會聊天模式、接受邀請、訊息通知。 */
public final class PlayerSettings {
    private final UUID playerId;
    private boolean guildChat;
    private boolean acceptInvites = true;
    private boolean notifications = true;

    public PlayerSettings(UUID playerId) { this.playerId = playerId; }
    public UUID playerId() { return playerId; }
    public boolean guildChat() { return guildChat; }
    public boolean acceptInvites() { return acceptInvites; }
    public boolean notifications() { return notifications; }
    public void setGuildChat(boolean v) { this.guildChat = v; }
    public void setAcceptInvites(boolean v) { this.acceptInvites = v; }
    public void setNotifications(boolean v) { this.notifications = v; }
}
