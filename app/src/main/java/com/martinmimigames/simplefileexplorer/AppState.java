package com.martinmimigames.simplefileexplorer;

import android.content.res.Configuration;

import java.io.File;
import java.util.Comparator;

/**
 * Mutable UI state shared by the activity and its controllers.
 */
final class AppState {

    String sorterName;
    boolean sorterAscending;
    String filePath;
    File parent;
    int theme;
    int iconSize;
    boolean thumbnailsEnabled;
    boolean showHidden;
    byte mode;

    AppState() {
        mode = Mode.IDLE;
    }

    static final class Theme {

        static final int LIGHT_THEME = Configuration.UI_MODE_NIGHT_NO;
        static final int DARK_THEME = Configuration.UI_MODE_NIGHT_YES;
        static final int AMOLED_THEME = 0x40;
        static final int SYSTEM_THEME = -1;
    }

    static final class Sorters {
        private static final Comparator<Long> LONG_COMPARATOR = (i1, i2) ->
                i1 < i2 ? -1 : (i1 > i2 ? 1 : 0);

        static final Comparator<File> DESCENDING_CHARACTER = (f1, f2) -> f2.getName().compareToIgnoreCase(f1.getName());
        static final String DESCENDING_CHARACTER_SORTER_TAG = "character";

        static final Comparator<File> DESCENDING_MODIFIED_TIME = (f1, f2) -> LONG_COMPARATOR.compare(f2.lastModified(), f1.lastModified());
        static final String DESCENDING_MODIFIED_TIME_SORTER_TAG = "modified";

        static final Comparator<File> DESCENDING_FILE_SIZE = (f1, f2) -> LONG_COMPARATOR.compare(f2.length(), f1.length());
        static final String DESCENDING_FILE_SIZE_TAG = "size";
    }

    static final class Mode {

        static final byte IDLE = 0;
        static final byte SELECT = 1;
        static final byte PASTE = 2;
        static final byte OPEN_FILE = 3;
    }
}
