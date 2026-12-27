package io.github.deathbeam.plugins.fixedhidechat;

import net.runelite.client.config.*;
import java.awt.event.*;

@ConfigGroup("FixedHideChat")
public interface FixedHideChatConfig extends Config
{
	@ConfigItem(
			position = 0,
			keyName = "resizeViewport",
			name = "Resize viewport",
			description = "Resize viewport when opening/closing chat"
	)
	default boolean resizeViewport()
	{
		return false;
	}

	@ConfigItem(
			keyName = "hideChatHotkey",
			name = "Hide hotkey",
			description = "Hotkey used to hide the chat.<br>"
					+ "Can be a combination of keys (e.g. ctrl+L). Set the key to 'Not set' to disable this setting.",
			position = 1
	)
	default Keybind hideChatHotkey() {
		return new Keybind(KeyEvent.VK_ESCAPE, 0);
	}

	@ConfigItem(
			keyName = "toggleChatHotkey",
			name = "Toggle hotkey",
			description = "Hotkey used to show/hide the chat. The game won't also act on this key.<br>"
					+ "Takes priority if the hide hotkey is set to the same key. Set the key to 'Not set' to disable this setting.",
			position = 2
	)
	default Keybind toggleChatHotkey()
	{
		return Keybind.NOT_SET;
	}
}
