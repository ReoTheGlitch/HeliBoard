/*
 * Copyright (C) 2013 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package helium314.keyboard.keyboard.emoji;

import static helium314.keyboard.keyboard.internal.keyboard_parser.EmojiParserKt.EMOJI_HINT_LABEL;

import android.content.SharedPreferences;
import android.text.TextUtils;

import helium314.keyboard.keyboard.internal.KeyboardIconsSet;
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode;
import helium314.keyboard.latin.common.Constants;
import helium314.keyboard.latin.common.StringUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import helium314.keyboard.keyboard.Key;
import helium314.keyboard.keyboard.Keyboard;
import helium314.keyboard.keyboard.internal.PopupKeySpec;
import helium314.keyboard.latin.settings.Settings;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * This is a Keyboard class where you can add keys dynamically shown in a grid layout
 */
final class DynamicGridKeyboard extends Keyboard {
    private static final String TAG = DynamicGridKeyboard.class.getSimpleName();
    private final Object mLock = new Object();

    private final int mHorizontalStep;
    private final int mHorizontalGap;
    private final int mVerticalStep;
    private final int mColumnsNum;
    private final int mMaxKeyCount;
    private final boolean mFixedRowCount;
    private final boolean mIsRecents;
    private boolean mIsFavorites;
    private boolean mIsMostUsed;
    private float mCustomColumns = 0; // more than 0: keys have the width of a row divided by this
    private final ArrayDeque<GridKey> mGridKeys = new ArrayDeque<>();
    private final ArrayDeque<Key> mPendingKeys = new ArrayDeque<>();

    private List<Key> mCachedGridKeys;
    private final ArrayList<Integer> mEmptyColumnIndices = new ArrayList<>(4);

    public static DynamicGridKeyboard ofKeyCount(SharedPreferences prefs, Keyboard templateKeyboard,
            int maxKeyCount, boolean isRecents, int width) {
        return new DynamicGridKeyboard(prefs, templateKeyboard, maxKeyCount, isRecents, width, false);
    }

    /** the favorite emojis, a long-press removes an emoji */
    public static DynamicGridKeyboard ofFavorites(SharedPreferences prefs, Keyboard templateKeyboard, int maxKeyCount, int width) {
        final DynamicGridKeyboard keyboard = new DynamicGridKeyboard(prefs, templateKeyboard, maxKeyCount, false, width, false);
        keyboard.mIsFavorites = true;
        return keyboard;
    }

    /** one row of the most used emojis, a long-press can add an emoji to the favorites or remove it from the row */
    public static DynamicGridKeyboard ofMostUsed(SharedPreferences prefs, Keyboard templateKeyboard, int width) {
        final DynamicGridKeyboard keyboard = new DynamicGridKeyboard(prefs, templateKeyboard, 1, false, width, true);
        keyboard.mIsMostUsed = true;
        return keyboard;
    }

    /**
     * keys of equal width, [columns] of them fill a row (e.g. 3 wide keys for kaomoji, or 10 for a qwerty layout).
     * Keys are placed one after another, or at the position given in [addKeyAt].
     */
    public static DynamicGridKeyboard ofColumns(SharedPreferences prefs, Keyboard templateKeyboard, int maxKeyCount, int width, float columns) {
        final DynamicGridKeyboard keyboard = new DynamicGridKeyboard(prefs, templateKeyboard, maxKeyCount, false, width, false);
        keyboard.mCustomColumns = columns;
        return keyboard;
    }

    public static DynamicGridKeyboard ofRowCount(SharedPreferences prefs, Keyboard templateKeyboard,
            int maxRowCount, boolean isRecents, int width) {
        return new DynamicGridKeyboard(prefs, templateKeyboard, maxRowCount, isRecents, width, true);
    }

    private DynamicGridKeyboard(SharedPreferences prefs, Keyboard templateKeyboard,
            int maxCount, boolean isRecents, int width, boolean fixedRowCount) {
        super(templateKeyboard);
        // todo: would be better to keep them final and not require width, but how to properly set width of the template keyboard?
        //  an alternative would be to always create the templateKeyboard with full width
        final int paddingWidth = mOccupiedWidth - mBaseWidth;
        mBaseWidth = width - paddingWidth;
        mOccupiedWidth = width;
        final float spacerWidth = Settings.getValues().mSplitKeyboardSpacerRelativeWidth * mBaseWidth;
        final Key key0 = getTemplateKey(Constants.RECENTS_TEMPLATE_KEY_CODE_0);
        final Key key1 = getTemplateKey(Constants.RECENTS_TEMPLATE_KEY_CODE_1);
        final int horizontalGap = Math.abs(key1.getX() - key0.getX()) - key0.getWidth();
        final float widthScale = determineWidthScale(key0.getWidth() + horizontalGap);
        mHorizontalGap = (int) (horizontalGap * widthScale);
        mHorizontalStep = (int) ((key0.getWidth() + horizontalGap) * widthScale);
        mVerticalStep = (int) ((key0.getHeight() + mVerticalGap) / Math.sqrt(Settings.getValues().mKeyboardHeightScale));
        mColumnsNum = mBaseWidth / mHorizontalStep;
        if (spacerWidth > 0)
            setSpacerColumns(spacerWidth);
        mMaxKeyCount = fixedRowCount? maxCount * getOccupiedColumnCount() : maxCount;
        mFixedRowCount = fixedRowCount;
        mIsRecents = isRecents;
    }

    private void setSpacerColumns(final float spacerWidth) {
        int spacerColumnsWidth = (int) (spacerWidth / mHorizontalStep);
        if (spacerColumnsWidth == 0) return;
        if (mColumnsNum % 2 != spacerColumnsWidth % 2)
            spacerColumnsWidth++;
        final int leftmost;
        final int rightmost;
        if (spacerColumnsWidth % 2 == 0) {
            int center = mColumnsNum / 2;
            leftmost = center - (spacerColumnsWidth / 2 - 1);
            rightmost = center + spacerColumnsWidth / 2;
        } else {
            int center = mColumnsNum / 2 + 1;
            leftmost = center - spacerColumnsWidth / 2;
            rightmost = center + spacerColumnsWidth / 2;
        }
        for (int i = leftmost; i <= rightmost; i++) {
            mEmptyColumnIndices.add(i - 1);
        }
    }

    // determine a width scale so emojis evenly fill the entire width
    private float determineWidthScale(final float horizontalStep) {
        final float columnsNumRaw = mBaseWidth / horizontalStep;
        final float columnsNum = Math.round(columnsNumRaw);
        return columnsNumRaw / columnsNum;
    }

    private Key getTemplateKey(final int code) {
        for (final Key key : super.getSortedKeys()) {
            if (key.getCode() == code) {
                return key;
            }
        }
        throw new RuntimeException("Can't find template key: code=" + code);
    }

    // height is dynamic if we don't have a fixed row count
    int getOccupiedHeight() {
        if (mCustomColumns > 0) {
            int rows = 0;
            synchronized (mLock) {
                int index = 0;
                for (GridKey gridKey : mGridKeys) {
                    rows = Math.max(rows, (gridKey.mSlotRow >= 0 ? gridKey.mSlotRow : index / Math.max(1, (int) mCustomColumns)) + 1);
                    index++;
                }
            }
            return rows * mVerticalStep;
        }
        final int count = mFixedRowCount ? mMaxKeyCount : mGridKeys.size();
        final int row = (count - 1) / getOccupiedColumnCount() + 1;
        return row * mVerticalStep;
    }

    public int getColumnCount() {
        return mColumnsNum;
    }

    public int getOccupiedColumnCount() {
        return mColumnsNum - mEmptyColumnIndices.size();
    }

    public void addPendingKey(final Key usedKey) {
        synchronized (mLock) {
            mPendingKeys.addLast(usedKey);
        }
    }

    public boolean isRecents() {
        return mIsRecents;
    }

    public boolean isFavorites() {
        return mIsFavorites;
    }

    public boolean isMostUsed() {
        return mIsMostUsed;
    }

    public void removeMostUsedKey(Key key) {
        EmojiUsage.remove(emojiOf(key));
        synchronized (mLock) {
            mGridKeys.removeIf(gridKey -> emojiOf(gridKey).equals(emojiOf(key)));
            mCachedGridKeys = null;
            updateCoordinates();
        }
    }

    /** marks the emoji with a star, it is shown first in the favorites. Returns false if there are too many favorites */
    public boolean addFavoriteKey(Key key) {
        if (!FavoriteEmojis.add(emojiOf(key))) return false;
        addKey(key, true);
        return true;
    }

    public void removeFavoriteKey(Key key) {
        FavoriteEmojis.remove(emojiOf(key));
        synchronized (mLock) {
            mGridKeys.removeIf(gridKey -> emojiOf(gridKey).equals(emojiOf(key)));
            mCachedGridKeys = null;
            updateCoordinates();
        }
    }

    private static String emojiOf(Key key) {
        final String outputText = key.getOutputText();
        return outputText != null ? outputText : StringUtils.newSingleCodePointString(key.getCode());
    }

    public void removeRecentsKey(Key key) {
        String outputText = key.getOutputText();
        if (outputText != null) RecentEmojis.remove(outputText);
        else RecentEmojis.removeCodepoint(key.getCode());
        if (!(key instanceof GridKey)) return;
        synchronized (mLock) {
            mGridKeys.remove(key);
            mCachedGridKeys = null;
            updateCoordinates();
        }
    }

    public void flushPendingRecentKeys() {
        synchronized (mLock) {
            while (!mPendingKeys.isEmpty()) {
                Key key = mPendingKeys.pollFirst();
                addKey(key, true);
                saveRecentKey(key);
            }
        }
    }

    public void addKeyFirst(Key usedKey) {
        if (usedKey.getCode() == KeyCode.UNSPECIFIED) return;
        addKey(usedKey, true);
        if (mIsRecents) {
            saveRecentKey(usedKey);
        }
    }

    public void addKeyLast(final Key usedKey) {
        addKey(usedKey, false);
    }

    /** adds the key at a fixed place, [column] can be in the middle of two columns (like the rows of a qwerty layout) */
    public void addKeyAt(final Key usedKey, final int row, final float column) {
        addKey(usedKey, false);
        synchronized (mLock) {
            final GridKey key = mGridKeys.peekLast();
            if (key == null) return;
            key.mSlotRow = row;
            key.mSlotColumn = column;
            updateCoordinates();
        }
    }

    public void removeAllKeys() {
        synchronized (mLock) {
            mGridKeys.clear();
            mPendingKeys.clear();
            mCachedGridKeys = null;
        }
    }

    private void addKey(final Key usedKey, final boolean addFirst) {
        if (usedKey == null) {
            return;
        }
        synchronized (mLock) {
            mCachedGridKeys = null;
            // When a key is added to recents keyboard, we don't want to keep its popup keys
            // neither its hint label. Also, we make sure its background type is matching our keyboard
            // if key comes from another keyboard (ie. a {@link PopupKeysKeyboard}).
            // Check if hint was a more emoji indicator and prevent its copy if popup keys aren't copied
            final boolean ownPopups = mIsRecents || mIsFavorites || mIsMostUsed;
            boolean dropHintLabel = ownPopups && EMOJI_HINT_LABEL.equals(usedKey.getHintLabel());
            GridKey key = new GridKey(usedKey,
                    mIsRecents || mIsMostUsed ? RECENT_POPUP_KEYS : mIsFavorites ? REMOVE_POPUP_KEYS : usedKey.getPopupKeys(),
                    dropHintLabel ? null : usedKey.getHintLabel(),
                    ownPopups ? Key.BACKGROUND_TYPE_EMPTY : usedKey.getBackgroundType());
            while (mGridKeys.remove(key)) {
                // Remove duplicate keys.
            }
            if (addFirst) {
                mGridKeys.addFirst(key);
            } else {
                mGridKeys.addLast(key);
            }
            while (mGridKeys.size() > mMaxKeyCount) {
                mGridKeys.removeLast();
            }
            updateCoordinates();
        }
    }

    private void updateCoordinates() {
        if (mCustomColumns > 0) {
            final float keyStep = mBaseWidth / mCustomColumns;
            final int columns = Math.max(1, (int) mCustomColumns);
            int index = 0;
            for (GridKey gridKey : mGridKeys) {
                final int row = gridKey.mSlotRow >= 0 ? gridKey.mSlotRow : index / columns;
                final float column = gridKey.mSlotRow >= 0 ? gridKey.mSlotColumn : index % columns;
                final int x0 = (int) (column * keyStep) + mHorizontalGap / 2;
                final int x1 = (int) ((column + 1) * keyStep) + mHorizontalGap / 2;
                gridKey.updateCoordinates(x0, row * mVerticalStep + mVerticalGap / 2, x1, (row + 1) * mVerticalStep + mVerticalGap / 2);
                gridKey.mCustomWidth = (int) keyStep - mHorizontalGap;
                index++;
            }
            return;
        }
        int index = 0;
        for (GridKey gridKey : mGridKeys) {
            while (mEmptyColumnIndices.contains(index % mColumnsNum)) {
                index++;
            }
            int keyX0 = getKeyX0(index);
            int keyY0 = getKeyY0(index);
            int keyX1 = getKeyX1(index);
            int keyY1 = getKeyY1(index);
            gridKey.updateCoordinates(keyX0, keyY0, keyX1, keyY1);
            index++;
        }
    }

    private void saveRecentKey(@Nullable Key key) {
        if (key == null) return;
        String outputText = key.getOutputText();
        if (outputText != null) RecentEmojis.add(outputText);
        else RecentEmojis.addCodepoint(key.getCode());
    }

    private Key getKeyByCode(final Collection<DynamicGridKeyboard> keyboards,
            final int code) {
        for (final DynamicGridKeyboard keyboard : keyboards) {
            for (final Key key : keyboard.getSortedKeys()) {
                if (key.getCode() == code) {
                    return key;
                }
            }
        }

        // fall back to creating the key
        return new Key(getTemplateKey(Constants.RECENTS_TEMPLATE_KEY_CODE_0), null, null, Key.BACKGROUND_TYPE_EMPTY, code, null);
    }

    private Key getKeyByOutputText(final Collection<DynamicGridKeyboard> keyboards,
            final String outputText) {
        for (final DynamicGridKeyboard keyboard : keyboards) {
            for (final Key key : keyboard.getSortedKeys()) {
                if (outputText.equals(key.getOutputText())) {
                    return key;
                }
            }
        }

        // fall back to creating the key
        return new Key(getTemplateKey(Constants.RECENTS_TEMPLATE_KEY_CODE_0), null, null, Key.BACKGROUND_TYPE_EMPTY, 0, outputText);
    }

    public void loadRecentKeys(Collection<DynamicGridKeyboard> keyboards) {
        loadKeys(RecentEmojis.get(), keyboards);
    }

    public void loadFavoriteKeys(Collection<DynamicGridKeyboard> keyboards) {
        loadKeys(FavoriteEmojis.get(), keyboards);
    }

    /** replaces the keys with the currently most used emojis */
    public void loadMostUsedKeys(Collection<DynamicGridKeyboard> keyboards) {
        removeAllKeys();
        loadKeys(EmojiUsage.getTop(getOccupiedColumnCount()), keyboards);
    }

    private void loadKeys(List<String> emojis, Collection<DynamicGridKeyboard> keyboards) {
        for (String emoji : emojis) {
            Key key;
            if (StringUtils.codePointCount(emoji) == 1) {
                int code = Character.codePointAt(emoji, 0);
                key = getKeyByCode(keyboards, code);
            } else {
                key = getKeyByOutputText(keyboards, emoji);
            }
            addKeyLast(key);
        }
    }

    private int getKeyX0(final int index) {
        final int column = index % mColumnsNum;
        return column * mHorizontalStep + mHorizontalGap / 2;
    }

    private int getKeyX1(final int index) {
        final int column = index % mColumnsNum + 1;
        return column * mHorizontalStep + mHorizontalGap / 2;
    }

    private int getKeyY0(final int index) {
        final int row = index / mColumnsNum;
        return row * mVerticalStep + mVerticalGap / 2;
    }

    private int getKeyY1(final int index) {
        final int row = index / mColumnsNum + 1;
        return row * mVerticalStep + mVerticalGap / 2;
    }

    @NonNull
    @Override
    public List<Key> getSortedKeys() {
        synchronized (mLock) {
            if (mCachedGridKeys != null) {
                return mCachedGridKeys;
            }
            final ArrayList<Key> cachedKeys = new ArrayList<>(mGridKeys);
            mCachedGridKeys = Collections.unmodifiableList(cachedKeys);
            return mCachedGridKeys;
        }
    }

    // Delete button shown when long-pressing a key in the recents or favorites category.
    private static final PopupKeySpec[] REMOVE_POPUP_KEYS = {
        new PopupKeySpec(KeyboardIconsSet.PREFIX_ICON + KeyboardIconsSet.NAME_BIN
            + "|!code/" + KeyCode.UNSPECIFIED, false, Locale.ROOT)
    };
    // in the recents, a long-press also shows a star that adds the emoji to the favorites
    private static final PopupKeySpec[] RECENT_POPUP_KEYS = {
        new PopupKeySpec("★|!code/" + KeyCode.EMOJI_FAVORITE, false, Locale.ROOT),
        REMOVE_POPUP_KEYS[0]
    };

    @NonNull
    @Override
    public List<Key> getNearestKeys(final int x, final int y) {
        // TODO: Calculate the nearest key index in mGridKeys from x and y.
        return getSortedKeys();
    }

    static final class GridKey extends Key {
        private int mCurrentX;
        private int mCurrentY;
        private int mCustomWidth = -1; // -1: the width of the original key
        private int mSlotRow = -1; // -1: placed after the previous key
        private float mSlotColumn;

        public GridKey(@NonNull final Key originalKey, @Nullable final PopupKeySpec[] popupKeys,
             @Nullable final String labelHint, final int backgroundType) {
            super(originalKey, popupKeys, labelHint, backgroundType);
        }

        public void updateCoordinates(final int x0, final int y0, final int x1, final int y1) {
            mCurrentX = x0;
            mCurrentY = y0;
            getHitBox().set(x0, y0, x1, y1);
        }

        @Override
        public int getX() {
            return mCurrentX;
        }

        @Override
        public int getY() {
            return mCurrentY;
        }

        @Override
        public int getWidth() {
            return mCustomWidth >= 0 ? mCustomWidth : super.getWidth();
        }

        @Override
        public boolean equals(final Object o) {
            if (!(o instanceof final Key key)) return false;
            if (getCode() != key.getCode()) return false;
            if (!TextUtils.equals(getLabel(), key.getLabel())) return false;
            return TextUtils.equals(getOutputText(), key.getOutputText());
        }

        @NonNull
        @Override
        public String toString() {
            return "GridKey: " + super.toString();
        }
    }
}
