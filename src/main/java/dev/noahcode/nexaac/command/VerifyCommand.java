package dev.noahcode.nexaac.command;

import dev.noahcode.nexaac.NexaAC;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public class VerifyCommand implements CommandExecutor {
    private final NexaAC plugin;

    public VerifyCommand(NexaAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Only players can use this command.");
            return true;
        }

        Player player = (Player) sender;
        String code = plugin.generateVerificationCode(player.getName());

        player.sendMessage("");
        player.sendMessage(ChatColor.GRAY + "▎ " + ChatColor.GREEN + ChatColor.BOLD + "Nexa Verification");
        
        net.md_5.bungee.api.chat.TextComponent codeMsg = new net.md_5.bungee.api.chat.TextComponent(ChatColor.GRAY + "▎ " + ChatColor.YELLOW + "Your verification code is: ");
        net.md_5.bungee.api.chat.TextComponent codeComponent = new net.md_5.bungee.api.chat.TextComponent(ChatColor.GOLD + "" + ChatColor.BOLD + code);
        codeComponent.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(net.md_5.bungee.api.chat.ClickEvent.Action.COPY_TO_CLIPBOARD, code));
        codeComponent.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT, new net.md_5.bungee.api.chat.hover.content.Text(ChatColor.GRAY + "Click to copy code to clipboard")));
        codeMsg.addExtra(codeComponent);
        
        player.spigot().sendMessage(codeMsg);
        player.sendMessage(ChatColor.GRAY + "▎ " + ChatColor.WHITE + "Click the code above to copy it, then paste it in Discord.");
        player.sendMessage("");

        return true;
    }
}
