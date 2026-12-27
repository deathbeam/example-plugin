package io.github.deathbeam.plugins.fixedhidechat;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.*;
import javax.inject.Inject;

import com.google.inject.*;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.SpritePixels;
import net.runelite.api.events.BeforeRender;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.gameval.SpriteID;
import net.runelite.api.widgets.*;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.*;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.input.KeyListener;
import net.runelite.client.input.KeyManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.util.ImageUtil;

import static io.github.deathbeam.plugins.fixedhidechat.FixedHideChatConstants.*;

@Slf4j
@PluginDescriptor(
	name = "Fixed Mode Hide Chat",
	description = "Hides chatbox in fixed mode and expands the view"
)
public class FixedHideChatPlugin extends Plugin implements KeyListener
{
	private static final int FIXED_HIDE_CHAT_LEFT_BORDER_SPRITE_ID = -206;
	private static final int FIXED_HIDE_CHAT_RIGHT_BORDER_SPRITE_ID = -207;
	private static final int FIXED_HIDE_CHAT_PARENT_WIDTH = 519;
	private static final int FIXED_HIDE_CHAT_LEFT_BORDER_WIDTH = 4;
	private static final int FIXED_HIDE_CHAT_RIGHT_BORDER_WIDTH = 3;
	private static final int FIXED_HIDE_CHAT_BORDER_HEIGHT = 142;

	@Inject
	private Client client;

	@Inject
	private FixedHideChatConfig config;

	@Inject
	private ClientThread clientThread;

	@Inject
	private KeyManager keyManager;

	@Inject
	private SpriteManager spriteManager;

	private int lastMenu = 0;
	private boolean hideChat = true;
	private boolean hideChatPrevious = hideChat;
	private boolean consumeTyped = false;
	private boolean fixedHideChatBorderSpritesLoaded;
	private SpritePixels lastWindowFrameLeftSprite;
	private SpritePixels lastSidePanelLeftUpperSprite;

	@Override
	protected void startUp() throws Exception
	{
		// Register listener
		keyManager.registerKeyListener(this);
	}

	@Override
	protected void shutDown() throws Exception
	{
		// Unregister listener
		keyManager.unregisterKeyListener(this);

		// Reset menu state
		hideChat = true;
		lastMenu = 0;

		// Reset widgets and sprite overrides
		clientThread.invoke(() ->
		{
			resetWidgets();
			resetFixedHideChatBorderSprites();
		});
	}

	@Override
	public void keyTyped(KeyEvent e)
	{
		// Don't type the hotkey's character into the chat
		if (consumeTyped)
		{
			e.consume();
		}
	}

	@Override
	public void keyPressed(KeyEvent e)
	{
		consumeTyped = false;

		if (client.isResized())
		{
			return;
		}

		// Consume the press so the game doesn't also act on a bound key.
		// The actual toggle/hide happens on release, because some keys
		// (e.g. numpad *) may only emit a release event.
		if (config.toggleChatHotkey().matches(e) || (config.hideChatHotkey().matches(e) && !hideChat))
		{
			// A modifier on its own types nothing, so don't block typing while it's held
			consumeTyped = Keybind.getModifierForKeyCode(e.getKeyCode()) == null;
			e.consume();
		}
	}

	@Override
	public void keyReleased(KeyEvent e)
	{
		if (client.isResized())
		{
			return;
		}

		if (config.toggleChatHotkey().matches(e))
		{
			hideChat = !hideChat;
			e.consume();
		}
		else if (config.hideChatHotkey().matches(e) && !hideChat)
		{
			hideChat = true;
			e.consume();
		}
	}

	// Recursive function to traverse through widgets & children
	private boolean isWidgetFound(Object object) {
		if (object instanceof Widget) {
			Widget widget = (Widget) object;
			if (!widget.isSelfHidden()) {
				return !widget.isHidden();
			}
		}

		if (object instanceof Widget[]) {
			Widget[] widgetArray = Arrays.copyOf((Widget[]) object, ((Widget[]) object).length);
			for (Object widgetElement : widgetArray) {
				return isWidgetFound(widgetElement);
			}
		}
		return false;
	}

	@Subscribe
	public void onBeforeRender(final BeforeRender event)
	{
		if (client.isResized())
		{
			resetFixedHideChatBorders();
			return;
		}

		// Bank container sometimes moves offscreen on resize and quick inputs, workaround
		final Widget bankWidget = client.getWidget(ComponentID.BANK_CONTAINER);
		if (bankWidget != null && !bankWidget.isSelfHidden())
		{
			// call [clientscript,bankmain_init] because otherwise the tag tabs don't extend properly
			// but don't call it every frame because then performance tanks
			// Causes a very slight flicker of the tag tab above the swap button sadly when opening the bag without the chat hidden
			if (hideChatPrevious != hideChat)
			{
				client.createScriptEventBuilder(bankWidget.getOnLoadListener())
					.setSource(bankWidget)
					.build()
					.run();
			}
			changeWidgetXY(bankWidget, BANK_X);
		}

		// The seed vault container sometimes moves offscreen on resize and quick inputs, workaround
		final Widget seedVaultWidget = client.getWidget(41353217);
		if (seedVaultWidget != null && !seedVaultWidget.isSelfHidden())
		{
			changeWidgetXY(seedVaultWidget, 6);
		}

		if (!hideChat && config.resizeViewport())
		{
			setViewSizeTo(EXPANDED_VIEW_HEIGHT, DEFAULT_VIEW_HEIGHT);
		} else	{
			// Expand the view height
			setViewSizeTo(DEFAULT_VIEW_HEIGHT, EXPANDED_VIEW_HEIGHT);
		}

		final Widget chatboxMessages = client.getWidget(ComponentID.CHATBOX_FRAME);

		if (chatboxMessages != null)
		{
			boolean found = !hideChat;

			// Check if any auto-expand interface is open
			if (!found) {
				for (final Map.Entry<Integer, Integer> widgets : AUTO_EXPAND_WIDGETS) {
					final Widget fairyRingSearch = client.getWidget(InterfaceID.CHATBOX, 38);
					if (fairyRingSearch != null) {
						Widget[] fairyRingArray = fairyRingSearch.getDynamicChildren();
						if (fairyRingArray.length > 0) {
							if (fairyRingArray[0] != null && fairyRingArray[0].getText().contains("fairy")) {
								found = true;
								break;
							}
						}
					}

					final Widget widget = client.getWidget(widgets.getKey(), widgets.getValue());
					if (widget != null && !widget.isSelfHidden()) {
						final Widget[] nestedChildren = widget.getNestedChildren();
						final Widget[] staticChildren = widget.getStaticChildren();

						if (staticChildren != null && staticChildren.length > 0) {
							found = isWidgetFound(staticChildren);
						}
						else if (nestedChildren != null && nestedChildren.length > 0) {
							found = isWidgetFound(nestedChildren);
						} else {
							found = isWidgetFound(widget);
						}

						if (found) {
							break;
						}
					}
				}
			}
			// Resize some widgets that might interfere with having expanded chat
			setWidgetsSizeTo(
				found ? EXPANDED_VIEW_WIDGET_HEIGHT : DEFAULT_VIEW_WIDGET_HEIGHT,
				found ? DEFAULT_VIEW_WIDGET_HEIGHT : EXPANDED_VIEW_WIDGET_HEIGHT);

			// Hide/show chat messages
			chatboxMessages.setHidden(!found);
		}

		fixedHideChatBorders();

		hideChatPrevious = hideChat;
	}

	@Subscribe
	public void onMenuOptionClicked(final MenuOptionClicked event)
	{
		if (!"Switch tab".equals(event.getMenuOption()))
		{
			return;
		}

		final Widget chatboxMessages = client.getWidget(ComponentID.CHATBOX_FRAME);
		final int newMenu = event.getParam1(); // Param1 is the same as getWidget().getId()
		hideChat = true;

		if (newMenu != lastMenu || (chatboxMessages != null && chatboxMessages.isHidden()))
		{
			hideChat = false;
			lastMenu = newMenu;
		}
	}

	private static void changeWidgetXY(Widget widget, int xPosition)
	{
		widget.setOriginalX(xPosition);
		widget.setOriginalY(BANK_Y);
		widget.setXPositionMode(WidgetPositionMode.ABSOLUTE_LEFT);
		widget.setYPositionMode(WidgetPositionMode.ABSOLUTE_TOP);
		widget.revalidateScroll();
	}

	private static void setWidgetHeight(final Widget widget, final int height)
	{
		widget.setOriginalHeight(height);
		widget.setHeightMode(WidgetSizeMode.ABSOLUTE);
		widget.revalidateScroll();
	}

	private static void changeWidgetHeight(int originalHeight, int newHeight, Widget widget)
	{
		if (widget.getHeight() == originalHeight)
		{
			setWidgetHeight(widget, newHeight);
			final Widget[] nestedChildren = widget.getNestedChildren();

			if (nestedChildren != null)
			{
				for (final Widget nestedChild : nestedChildren)
				{
					if (nestedChild.getHeight() == originalHeight)
					{
						setWidgetHeight(nestedChild, newHeight);
					}
				}
			}

			final Widget[] dynamicChildren = widget.getDynamicChildren();

			if (dynamicChildren != null)
			{
				for (final Widget child : dynamicChildren)
				{
					if (child.getHeight() == originalHeight)
					{
						setWidgetHeight(child, newHeight);
					}
				}
			}
		}
	}

	private void setWidgetsSizeTo(final int originalHeight, final int newHeight)
	{
		for (final Map.Entry<Integer, Integer> widgets : TO_CONTRACT_WIDGETS) // FIXED_VIEWPORT_BANK_POPUP_CONTAINER && FIXED_VIEWPORT_SEED_VAULT_INVENTORY_ITEM_CONTAINER
		{
			final Widget widget = widgets.getValue() == 0 ? client.getWidget(widgets.getKey()) : client.getWidget(widgets.getKey(), widgets.getValue());
			if (widget != null && !widget.isSelfHidden())
			{
				changeWidgetHeight(originalHeight, newHeight, widget);
			}
		}
	}

	private void setViewSizeTo(final int originalHeight, final int newHeight)
	{
		final Widget viewport = client.getWidget(net.runelite.api.gameval.InterfaceID.Toplevel.MAIN);

		if (viewport != null)
		{
			setWidgetHeight(viewport, newHeight);
		}

		final Widget fixedMain = client.getWidget(FIXED_MAIN.getKey(), FIXED_MAIN.getValue());

		if (fixedMain != null && fixedMain.getHeight() == originalHeight)
		{
			setWidgetHeight(fixedMain, newHeight);

			final Widget[] staticChildren = fixedMain.getStaticChildren();

			// Expand all children of the main fixed view
			for (final Widget child : staticChildren)
			{
				changeWidgetHeight(originalHeight, newHeight, child);
			}
		}

	}

	private void resetWidgets()
	{
		if (client.isResized())
		{
			return;
		}

		// Contract the view if it is expanded
		setViewSizeTo(EXPANDED_VIEW_HEIGHT, DEFAULT_VIEW_HEIGHT);
		setWidgetsSizeTo(EXPANDED_VIEW_WIDGET_HEIGHT, DEFAULT_VIEW_WIDGET_HEIGHT);

		// Show the chat messages widget again
		final Widget chatboxMessages = client.getWidget(ComponentID.CHATBOX_FRAME);

		if (chatboxMessages != null)
		{
			chatboxMessages.setHidden(false);
			resetFixedHideChatBorders();
		}
	}

	public void fixedHideChatBorders()
	{
		Widget chatboxMessages = client.getWidget(ComponentID.CHATBOX_FRAME);
		if (client.isResized() || chatboxMessages == null || !chatboxMessages.isHidden())
		{
			resetFixedHideChatBorders();
			return;
		}
		Widget chatbox = client.getWidget(ComponentID.CHATBOX_PARENT);
		if (chatbox != null)
		{
			// Generate border sprites if needed
			if (!updateFixedHideChatBorderSprites())
			{
				return;
			}

			if (chatbox.getChild(1) != null)
			{
				return;
			}

			Widget leftBorder = chatbox.createChild(-1, WidgetType.GRAPHIC);
			leftBorder.setSpriteId(FIXED_HIDE_CHAT_LEFT_BORDER_SPRITE_ID);
			leftBorder.setOriginalWidth(FIXED_HIDE_CHAT_LEFT_BORDER_WIDTH);
			leftBorder.setOriginalHeight(FIXED_HIDE_CHAT_BORDER_HEIGHT);
			leftBorder.setOriginalX(0);
			leftBorder.setOriginalY(0);
			leftBorder.setHidden(false);
			leftBorder.revalidate();

			Widget rightBorder = chatbox.createChild(-1, WidgetType.GRAPHIC);
			rightBorder.setSpriteId(FIXED_HIDE_CHAT_RIGHT_BORDER_SPRITE_ID);
			rightBorder.setOriginalWidth(FIXED_HIDE_CHAT_RIGHT_BORDER_WIDTH);
			rightBorder.setOriginalHeight(FIXED_HIDE_CHAT_BORDER_HEIGHT);
			rightBorder.setOriginalX(FIXED_HIDE_CHAT_PARENT_WIDTH - FIXED_HIDE_CHAT_RIGHT_BORDER_WIDTH);
			rightBorder.setOriginalY(0);
			rightBorder.setHidden(false);
			rightBorder.revalidate();
		}
	}

	public void resetFixedHideChatBorders()
	{
		Widget chatbox = client.getWidget(ComponentID.CHATBOX_PARENT);
		if (chatbox != null)
		{
			if (chatbox.getChild(1) != null)
			{
				chatbox.deleteAllChildren();
			}
		}
	}

	private boolean updateFixedHideChatBorderSprites()
	{
		final SpritePixels windowFrameLeftSprite = client.getSpriteOverrides().get(SpriteID.BACKLEFT1);
		final SpritePixels sidePanelLeftUpperSprite = client.getSpriteOverrides().get(SpriteID.SIDE_BACKGROUND_LEFT1);

		if (fixedHideChatBorderSpritesLoaded
			&& windowFrameLeftSprite == lastWindowFrameLeftSprite
			&& sidePanelLeftUpperSprite == lastSidePanelLeftUpperSprite)
		{
			return true;
		}

		final BufferedImage windowFrameLeft = windowFrameLeftSprite != null
			? windowFrameLeftSprite.toBufferedImage()
			: spriteManager.getSprite(SpriteID.BACKLEFT1, 0);
		final BufferedImage sidePanelLeftUpper = sidePanelLeftUpperSprite != null
			? sidePanelLeftUpperSprite.toBufferedImage()
			: spriteManager.getSprite(SpriteID.SIDE_BACKGROUND_LEFT1, 0);

		if (windowFrameLeft == null
			|| windowFrameLeft.getWidth() < FIXED_HIDE_CHAT_LEFT_BORDER_WIDTH
			|| windowFrameLeft.getHeight() <= 0
			|| sidePanelLeftUpper == null
			|| sidePanelLeftUpper.getWidth() < FIXED_HIDE_CHAT_RIGHT_BORDER_WIDTH
			|| sidePanelLeftUpper.getHeight() <= 0)
		{
			return false;
		}

		final int leftSourceY = Math.max(0, windowFrameLeft.getHeight() - FIXED_HIDE_CHAT_BORDER_HEIGHT);
		final int rightSourceY = 0;
		final BufferedImage leftBorder = flipSpriteVertically(
			cropSprite(
				windowFrameLeft,
				0,
				leftSourceY,
				FIXED_HIDE_CHAT_LEFT_BORDER_WIDTH
			)
		);
		final BufferedImage rightBorder = cropSprite(
			sidePanelLeftUpper,
			0,
			rightSourceY,
			FIXED_HIDE_CHAT_RIGHT_BORDER_WIDTH
		);

		client.getSpriteOverrides().put(
			FIXED_HIDE_CHAT_LEFT_BORDER_SPRITE_ID,
			ImageUtil.getImageSpritePixels(leftBorder, client)
		);
		client.getSpriteOverrides().put(
			FIXED_HIDE_CHAT_RIGHT_BORDER_SPRITE_ID,
			ImageUtil.getImageSpritePixels(rightBorder, client)
		);

		lastWindowFrameLeftSprite = windowFrameLeftSprite;
		lastSidePanelLeftUpperSprite = sidePanelLeftUpperSprite;
		fixedHideChatBorderSpritesLoaded = true;
		client.getWidgetSpriteCache().reset();
		return true;
	}

	private static BufferedImage cropSprite(final BufferedImage source, final int sourceX, final int sourceY, final int width)
	{
		final int sourceHeight = Math.min(FIXED_HIDE_CHAT_BORDER_HEIGHT, source.getHeight() - sourceY);
		final BufferedImage cropped = new BufferedImage(width, FIXED_HIDE_CHAT_BORDER_HEIGHT, BufferedImage.TYPE_INT_ARGB);
		final Graphics2D graphics = cropped.createGraphics();
		graphics.drawImage(
			source,
			0,
			0,
			width,
			FIXED_HIDE_CHAT_BORDER_HEIGHT,
			sourceX,
			sourceY,
			sourceX + width,
			sourceY + sourceHeight,
			null
		);
		graphics.dispose();
		return cropped;
	}

	private static BufferedImage flipSpriteVertically(final BufferedImage source)
	{
		final BufferedImage flipped = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
		final Graphics2D graphics = flipped.createGraphics();
		graphics.drawImage(source, 0, source.getHeight(), source.getWidth(), -source.getHeight(), null);
		graphics.dispose();
		return flipped;
	}

	private void resetFixedHideChatBorderSprites()
	{
		client.getSpriteOverrides().remove(FIXED_HIDE_CHAT_LEFT_BORDER_SPRITE_ID);
		client.getSpriteOverrides().remove(FIXED_HIDE_CHAT_RIGHT_BORDER_SPRITE_ID);
		fixedHideChatBorderSpritesLoaded = false;
		lastWindowFrameLeftSprite = null;
		lastSidePanelLeftUpperSprite = null;
		client.getWidgetSpriteCache().reset();
	}

	@Provides
	FixedHideChatConfig getConfig(ConfigManager configManager)
	{
		return configManager.getConfig(FixedHideChatConfig.class);
	}
}