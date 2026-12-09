// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.keyboard.emoji;

import helium314.keyboard.keyboard.Key;

/**
 * Interface to handle callbacks from child elements
 * such as Emoji buttons and keyboard views.
 */
public interface EmojiViewCallback {

    /**
     * Called when a key is pressed by the user
     */
    void onPressKey(Key key);

    /**
     * Called when a key is released.
     * This may be called without any prior call to {@link EmojiViewCallback#onPressKey(Key)},
     * for example when a key from a popup keys keyboard is selected by releasing touch on it.
     */
    void onReleaseKey(Key key);

    /**
     * Called from keyboard view to get an emoji description
     */
    String getDescription(String emoji);

    void onRemoveRecentsKey(Key key);

    /** the star in the long-press menu of a recent emoji was selected */
    void onAddFavoriteKey(Key key);

    /** the delete button in the long-press menu of a favorite emoji was selected */
    void onRemoveFavoriteKey(Key key);

    /** the delete button in the long-press menu of an emoji in the most used row was selected */
    default void onRemoveMostUsedKey(Key key) {}
}
