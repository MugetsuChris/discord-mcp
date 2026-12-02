package dev.saseq.services;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Icon;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.managers.GuildManager;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class DiscordService {

    private final JDA jda;

    @Value("${DISCORD_GUILD_ID:}")
    private String defaultGuildId;

    public DiscordService(JDA jda) {
        this.jda = jda;
    }

    private String resolveGuildId(String guildId) {
        if ((guildId == null || guildId.isEmpty()) && defaultGuildId != null && !defaultGuildId.isEmpty()) {
            return defaultGuildId;
        }
        return guildId;
    }

    /**
     * Retrieves detailed information about a specified Discord server.
     *
     * @param guildId Optional ID of the Discord server (guild). If not provided, the default server will be used.
     * @return A formatted string containing server details, including name, ID, owner, creation date, member count, channel counts, and boost status.
     */
    @Tool(name = "get_server_info", description = "Get detailed discord server information")
    public String getServerInfo(@ToolParam(description = "Discord server ID", required = false) String guildId) {
        guildId = resolveGuildId(guildId);
        if (guildId == null || guildId.isEmpty()) {
            throw new IllegalArgumentException("Discord server ID cannot be null");
        }

        Guild guild = jda.getGuildById(guildId);
        if (guild == null) {
            throw new IllegalArgumentException("Discord server not found by guildId");
        }
        String serverName = guild.getName();
        String serverId = guild.getId();
        Member owner = guild.retrieveOwner().complete();
        int totalMembers = guild.getMemberCount();
        int textChannelCount = guild.getTextChannels().size();
        int voiceChannelCount = guild.getVoiceChannels().size();
        int categoryCount = guild.getCategories().size();
        String creationDate = guild.getTimeCreated().toLocalDate().toString();
        int boostCount = guild.getBoostCount();
        String boostTier = guild.getBoostTier().toString();

        return "Server Name: " + serverName + "\n" +
                "Server ID: " + serverId + "\n" +
                "Owner: " + owner.getUser().getName() + "\n" +
                "Created On: " + creationDate + "\n" +
                "Members: " + totalMembers + "\n" +
                "Channels: " +
                " - Text: " + textChannelCount + "\n" +
                " - Voice: " + voiceChannelCount + "\n" +
                "  - Categories: " + categoryCount + "\n" +
                "Boosts: " +
                " - Count: " + boostCount + "\n" +
                " - Tier: " + boostTier;
    }

    /**
     * Edits server-level settings. Only the parameters that are provided are changed.
     */
    @Tool(name = "edit_server", description = "Edit server settings: name, icon, description, verification level, default notifications, explicit content filter, AFK channel/timeout, system channel. Only provided fields change.")
    public String editServer(@ToolParam(description = "Discord server ID", required = false) String guildId,
                             @ToolParam(description = "New server name (2-100 characters)", required = false) String name,
                             @ToolParam(description = "New server description (Community servers only)", required = false) String description,
                             @ToolParam(description = "HTTPS URL of a PNG/JPG/GIF/WEBP image to use as the server icon, or 'none' to remove it", required = false) String iconUrl,
                             @ToolParam(description = "Verification level: NONE, LOW, MEDIUM, HIGH, VERY_HIGH", required = false) String verificationLevel,
                             @ToolParam(description = "Default notifications: ALL_MESSAGES or MENTIONS_ONLY", required = false) String defaultNotifications,
                             @ToolParam(description = "Explicit content filter: OFF, NO_ROLE, ALL", required = false) String explicitContentFilter,
                             @ToolParam(description = "AFK voice channel ID, or 'none' to clear", required = false) String afkChannelId,
                             @ToolParam(description = "AFK timeout in seconds: 60, 300, 900, 1800, 3600", required = false) String afkTimeoutSeconds,
                             @ToolParam(description = "System messages text channel ID, or 'none' to clear", required = false) String systemChannelId) {
        guildId = resolveGuildId(guildId);
        if (guildId == null || guildId.isEmpty()) {
            throw new IllegalArgumentException("Discord server ID cannot be null");
        }
        Guild guild = jda.getGuildById(guildId);
        if (guild == null) {
            throw new IllegalArgumentException("Discord server not found by guildId");
        }

        GuildManager manager = guild.getManager();
        List<String> changes = new ArrayList<>();

        if (present(name)) {
            if (name.length() < 2 || name.length() > 100) {
                throw new IllegalArgumentException("name must be 2-100 characters");
            }
            manager.setName(name);
            changes.add("name -> " + name);
        }
        if (description != null) {
            manager.setDescription(description.isEmpty() ? null : description);
            changes.add("description updated");
        }
        if (present(iconUrl)) {
            if (iconUrl.equalsIgnoreCase("none")) {
                manager.setIcon(null);
                changes.add("icon removed");
            } else {
                manager.setIcon(downloadIcon(iconUrl));
                changes.add("icon updated");
            }
        }
        if (present(verificationLevel)) {
            Guild.VerificationLevel level = Guild.VerificationLevel.valueOf(verificationLevel.trim().toUpperCase(Locale.ROOT));
            manager.setVerificationLevel(level);
            changes.add("verification level -> " + level);
        }
        if (present(defaultNotifications)) {
            Guild.NotificationLevel level = Guild.NotificationLevel.valueOf(defaultNotifications.trim().toUpperCase(Locale.ROOT));
            manager.setDefaultNotificationLevel(level);
            changes.add("default notifications -> " + level);
        }
        if (present(explicitContentFilter)) {
            Guild.ExplicitContentLevel level = Guild.ExplicitContentLevel.valueOf(explicitContentFilter.trim().toUpperCase(Locale.ROOT));
            manager.setExplicitContentLevel(level);
            changes.add("explicit content filter -> " + level);
        }
        if (present(afkChannelId)) {
            if (afkChannelId.equalsIgnoreCase("none")) {
                manager.setAfkChannel(null);
                changes.add("AFK channel cleared");
            } else {
                VoiceChannel vc = guild.getVoiceChannelById(afkChannelId);
                if (vc == null) {
                    throw new IllegalArgumentException("Voice channel not found by afkChannelId");
                }
                manager.setAfkChannel(vc);
                changes.add("AFK channel -> " + vc.getName());
            }
        }
        if (present(afkTimeoutSeconds)) {
            Guild.Timeout timeout = Guild.Timeout.fromKey(Integer.parseInt(afkTimeoutSeconds.trim()));
            manager.setAfkTimeout(timeout);
            changes.add("AFK timeout -> " + timeout.getSeconds() + "s");
        }
        if (present(systemChannelId)) {
            if (systemChannelId.equalsIgnoreCase("none")) {
                manager.setSystemChannel(null);
                changes.add("system channel cleared");
            } else {
                TextChannel tc = guild.getTextChannelById(systemChannelId);
                if (tc == null) {
                    throw new IllegalArgumentException("Text channel not found by systemChannelId");
                }
                manager.setSystemChannel(tc);
                changes.add("system channel -> #" + tc.getName());
            }
        }

        if (changes.isEmpty()) {
            throw new IllegalArgumentException("No settings provided to change");
        }
        manager.complete();
        return "Updated server " + guild.getId() + ":\n- " + String.join("\n- ", changes);
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static Icon downloadIcon(String url) {
        URI uri = URI.create(url.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("iconUrl must be an https URL");
        }
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpResponse<byte[]> response = client.send(
                    HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IllegalArgumentException("Could not download icon: HTTP " + response.statusCode());
            }
            byte[] body = response.body();
            if (body.length > 10 * 1024 * 1024) {
                throw new IllegalArgumentException("Icon is larger than 10 MB");
            }
            return Icon.from(body);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Icon download interrupted", e);
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("Could not download icon: " + e.getMessage(), e);
        }
    }
}
