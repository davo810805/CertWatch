
package com.certwatch.net.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class SshTerminalView extends View {

    public interface OnTerminalInputListener {
        void onInput(String text);
    }

    public interface OnTerminalSizeChangedListener {
        void onTerminalSizeChanged(int columns, int rows);
    }

    private static class Cell {
        String value = " ";
        int foreground = Color.rgb(220, 220, 220);
        int background = Color.BLACK;
        boolean bold;
        int width = 1;
        boolean continuation;
    }

    private static final int MAX_SCROLLBACK_LINES = 2000;

    private static final int STRING_NONE = 0;
    private static final int STRING_OSC = 1;
    private static final int STRING_DCS = 2;
    private static final int STRING_APC = 3;
    private static final int STRING_PM = 4;
    private static final int STRING_SOS = 5;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backgroundPaint = new Paint();
    private final Rect textBounds = new Rect();

    private final List<Cell[]> screen = new ArrayList<>();
    private final List<Cell[]> alternateScreen = new ArrayList<>();
    private final List<Cell[]> scrollback = new ArrayList<>();

    private OnTerminalInputListener inputListener;
    private OnTerminalSizeChangedListener sizeChangedListener;

    private int columns = 80;
    private int rows = 24;

    private int cursorX;
    private int cursorY;

    private int savedCursorX;
    private int savedCursorY;

    private int alternateSavedCursorX;
    private int alternateSavedCursorY;

    private int scrollTop;
    private int scrollBottom = 23;

    private int foreground = Color.rgb(220, 220, 220);
    private int background = Color.BLACK;

    private int savedForeground = Color.rgb(220, 220, 220);
    private int savedBackground = Color.BLACK;

    private boolean bold;
    private boolean savedBold;

    private boolean cursorVisible = true;
    private boolean alternateMode;

    private boolean escapeMode;
    private boolean csiMode;
    private boolean escapeIntermediate;

    private boolean applicationCursorMode;
    private boolean applicationKeypadMode;
    private boolean autoWrapMode = true;
    private boolean originMode;

    private boolean pendingWrap;
    private boolean bracketedPasteMode;

    private int stringControlMode = STRING_NONE;
    private boolean stringEscapePending;

    private int scrollOffset;

    private float touchDownX;
    private float touchDownY;
    private float lastTouchY;
    private float touchRemainder;
    private boolean touchMoved;

    private boolean selectionMode;
    private int selectionStart = -1;
    private int selectionEnd = -1;

    private static final float TOUCH_THRESHOLD = 12f;

    private float characterWidth;
    private float characterHeight;
    private float textSize = 16f;

    private final StringBuilder escapeBuffer = new StringBuilder();

    private char pendingHighSurrogate;

    private final int[] palette = {
            Color.BLACK,
            Color.rgb(205, 49, 49),
            Color.rgb(13, 188, 121),
            Color.rgb(229, 229, 16),
            Color.rgb(36, 114, 200),
            Color.rgb(188, 63, 188),
            Color.rgb(17, 168, 205),
            Color.rgb(229, 229, 229),
            Color.rgb(102, 102, 102),
            Color.rgb(241, 76, 76),
            Color.rgb(35, 209, 139),
            Color.rgb(245, 245, 67),
            Color.rgb(59, 142, 234),
            Color.rgb(214, 112, 214),
            Color.rgb(41, 184, 219),
            Color.WHITE
    };

    public SshTerminalView(Context context) {
        super(context);
        initialize();
    }

    public SshTerminalView(Context context, AttributeSet attrs) {
        super(context, attrs);
        initialize();
    }

    public SshTerminalView(
            Context context,
            AttributeSet attrs,
            int defStyleAttr
    ) {
        super(context, attrs, defStyleAttr);
        initialize();
    }

    private void initialize() {
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(Color.BLACK);

        paint.setTypeface(Typeface.MONOSPACE);
        paint.setTextSize(textSize);
        paint.setColor(foreground);

        paint.getTextBounds("M", 0, 1, textBounds);

        characterWidth = paint.measureText("M");
        characterHeight = textSize * 1.35f;

        scrollBottom = rows - 1;

        resetScreen();
    }

    public void setOnTerminalInputListener(
            OnTerminalInputListener listener
    ) {
        inputListener = listener;
    }

    public void setOnTerminalSizeChangedListener(
            OnTerminalSizeChangedListener listener
    ) {
        sizeChangedListener = listener;

        if (listener != null && getWidth() > 0 && getHeight() > 0) {
            listener.onTerminalSizeChanged(columns, rows);
        }
    }

    public void write(String data) {
        if (data == null || data.isEmpty()) {
            return;
        }

        post(() -> {
            for (int i = 0; i < data.length(); i++) {
                processCharacter(data.charAt(i));
            }

            clampScrollOffset();
            invalidate();
        });
    }

    public void clear() {
        post(() -> {
            resetScreen();
            clampScrollOffset();
            clearSelection();
            invalidate();
        });
    }

    public int getTerminalColumns() {
        return columns;
    }

    public int getTerminalRows() {
        return rows;
    }

    private void resetScreen() {
        screen.clear();

        for (int i = 0; i < rows; i++) {
            screen.add(createEmptyLine());
        }

        cursorX = 0;
        cursorY = 0;

        savedCursorX = 0;
        savedCursorY = 0;

        scrollTop = 0;
        scrollBottom = rows - 1;

        foreground = Color.rgb(220, 220, 220);
        background = Color.BLACK;
        bold = false;

        cursorVisible = true;

        applicationCursorMode = false;
        applicationKeypadMode = false;
        autoWrapMode = true;
        originMode = false;
        pendingWrap = false;
        bracketedPasteMode = false;

        escapeMode = false;
        csiMode = false;
        escapeIntermediate = false;

        stringControlMode = STRING_NONE;
        stringEscapePending = false;

        pendingHighSurrogate = 0;

        escapeBuffer.setLength(0);
    }

    private Cell[] createEmptyLine() {
        Cell[] line = new Cell[columns];

        for (int i = 0; i < columns; i++) {
            line[i] = new Cell();
        }

        return line;
    }

    private void processCharacter(char c) {

        if (stringControlMode != STRING_NONE) {
            processStringControl(c);
            return;
        }

        if (escapeMode) {
            processEscape(c);
            return;
        }

        if (pendingHighSurrogate != 0) {
            if (Character.isLowSurrogate(c)) {
                int codePoint = Character.toCodePoint(
                        pendingHighSurrogate,
                        c
                );

                pendingHighSurrogate = 0;
                putCodePoint(codePoint);
                return;

            } else {
                putCodePoint(0xFFFD);
                pendingHighSurrogate = 0;
            }
        }

        if (Character.isHighSurrogate(c)) {
            pendingHighSurrogate = c;
            return;
        }

        if (Character.isLowSurrogate(c)) {
            putCodePoint(0xFFFD);
            return;
        }

        switch (c) {
            case '\u001B':
                escapeMode = true;
                csiMode = false;
                escapeIntermediate = false;
                escapeBuffer.setLength(0);
                return;

            case '\r':
                cursorX = 0;
                pendingWrap = false;
                return;

            case '\n':
            case '\u000B':
            case '\u000C':
                pendingWrap = false;
                lineFeed();
                return;

            case '\b':
                cursorX = Math.max(0, cursorX - 1);
                pendingWrap = false;
                return;

            case '\t':
                cursorX = Math.min(
                        columns - 1,
                        ((cursorX / 8) + 1) * 8
                );
                pendingWrap = false;
                return;

            case '\u0007':
                return;

            default:
                if (c >= 32 && c != 127) {
                    putCodePoint(c);
                }
        }
    }

    private void putCodePoint(int codePoint) {

        if (codePoint < 0 || codePoint > 0x10FFFF) {
            codePoint = 0xFFFD;
        }

        String value = new String(
                Character.toChars(codePoint)
        );

        int width = getCharacterWidth(codePoint);

        if (width == 0) {
            appendCombiningCharacter(value);
            return;
        }

        if (isJoinerContinuation(codePoint)) {
            appendCombiningCharacter(value);
            return;
        }

        putPrintableCharacter(value, width);
    }

    private int getCharacterWidth(int codePoint) {

        int type = Character.getType(codePoint);

        if (type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK) {
            return 0;
        }

        if (codePoint == 0x200D || codePoint == 0x200C) {
            return 0;
        }

        if (codePoint >= 0xFE00 && codePoint <= 0xFE0F) {
            return 0;
        }

        if (codePoint >= 0xE0100 && codePoint <= 0xE01EF) {
            return 0;
        }

        if (codePoint >= 0x1F3FB && codePoint <= 0x1F3FF) {
            return 0;
        }

        return isWideCodePoint(codePoint) ? 2 : 1;
    }

    private boolean isWideCodePoint(int c) {

        return
                (c >= 0x1100 && c <= 0x115F)
                || c == 0x2329
                || c == 0x232A
                || (c >= 0x2E80 && c <= 0xA4CF)
                || (c >= 0xAC00 && c <= 0xD7A3)
                || (c >= 0xF900 && c <= 0xFAFF)
                || (c >= 0xFE10 && c <= 0xFE19)
                || (c >= 0xFE30 && c <= 0xFE6F)
                || (c >= 0xFF00 && c <= 0xFF60)
                || (c >= 0xFFE0 && c <= 0xFFE6)
                || (c >= 0x20000 && c <= 0x3FFFD)
                || (c >= 0x1F000 && c <= 0x1FAFF)
                || (c >= 0x2600 && c <= 0x27BF);
    }

    private boolean isJoinerContinuation(int codePoint) {
        if (codePoint == 0x200D) {
            return true;
        }

        if (codePoint >= 0x1F3FB && codePoint <= 0x1F3FF) {
            return true;
        }

        return codePoint >= 0xFE00 && codePoint <= 0xFE0F;
    }

    private void appendCombiningCharacter(String value) {

        int x;

        if (pendingWrap) {
            x = columns - 1;
        } else {
            x = cursorX - 1;
        }

        if (x < 0 && cursorY > 0) {
            Cell[] previousLine = screen.get(cursorY - 1);

            x = columns - 1;

            while (x >= 0 && previousLine[x].continuation) {
                x--;
            }

            if (x >= 0) {
                previousLine[x].value += value;
                return;
            }
        }

        if (x < 0 || x >= columns) {
            return;
        }

        Cell[] line = screen.get(cursorY);

        while (x > 0 && line[x].continuation) {
            x--;
        }

        if (line[x] != null && !line[x].value.equals(" ")) {
            line[x].value += value;
        }
    }

    private void putPrintableCharacter(String value, int width) {

        if (pendingWrap) {
            if (autoWrapMode) {
                cursorX = 0;
                lineFeed();
            }

            pendingWrap = false;
        }

        cursorX = Math.max(0, Math.min(columns - 1, cursorX));

        if (width == 2 && cursorX == columns - 1) {
            if (autoWrapMode) {
                cursorX = 0;
                lineFeed();
            } else {
                value = "\uFFFD";
                width = 1;
            }
        }

        Cell[] line = screen.get(cursorY);

        clearWideCharacterAt(line, cursorX);

        if (width == 2) {
            clearWideCharacterAt(line, cursorX + 1);
        }

        Cell cell = line[cursorX];

        cell.value = value;
        cell.foreground = foreground;
        cell.background = background;
        cell.bold = bold;
        cell.width = width;
        cell.continuation = false;

        if (width == 2) {
            Cell next = new Cell();

            next.value = "";
            next.foreground = foreground;
            next.background = background;
            next.bold = bold;
            next.width = 0;
            next.continuation = true;

            line[cursorX + 1] = next;
        }

        int nextX = cursorX + width;

        if (nextX >= columns) {
            cursorX = columns - 1;
            pendingWrap = autoWrapMode;
        } else {
            cursorX = nextX;
        }
    }

    private void clearWideCharacterAt(Cell[] line, int x) {

        if (x < 0 || x >= line.length) {
            return;
        }

        Cell cell = line[x];

        if (cell == null) {
            line[x] = new Cell();
            return;
        }

        if (cell.continuation) {
            if (x > 0) {
                line[x - 1] = new Cell();
            }

            line[x] = new Cell();

        } else if (cell.width == 2) {
            line[x] = new Cell();

            if (x + 1 < line.length) {
                line[x + 1] = new Cell();
            }
        }
    }

    private void normalizeLine(Cell[] line) {

        for (int x = 0; x < line.length; x++) {

            Cell cell = line[x];

            if (cell == null) {
                line[x] = new Cell();
                continue;
            }

            if (cell.continuation) {
                if (x == 0
                        || line[x - 1] == null
                        || line[x - 1].width != 2
                        || line[x - 1].continuation) {
                    line[x] = new Cell();
                }

                continue;
            }

            if (cell.width == 2) {
                if (x + 1 >= line.length) {
                    line[x] = new Cell();
                    continue;
                }

                Cell next = line[x + 1];

                if (next == null || !next.continuation) {
                    Cell continuation = new Cell();

                    continuation.value = "";
                    continuation.foreground = cell.foreground;
                    continuation.background = cell.background;
                    continuation.bold = cell.bold;
                    continuation.width = 0;
                    continuation.continuation = true;

                    line[x + 1] = continuation;
                }

                x++;
            } else {
                cell.width = 1;
            }
        }
    }

    private void lineFeed() {
        if (cursorY == scrollBottom) {
            scrollRegionUp(1);
        } else if (cursorY < rows - 1) {
            cursorY++;
        }
    }

    private void reverseIndex() {
        if (cursorY == scrollTop) {
            scrollRegionDown(1);
        } else if (cursorY > 0) {
            cursorY--;
        }

        pendingWrap = false;
    }

    private void processStringControl(char c) {

        if (stringControlMode == STRING_OSC && c == '\u0007') {
            finishStringControl();
            return;
        }

        if (stringEscapePending) {
            if (c == '\\') {
                finishStringControl();
                return;
            }

            if (c == '\u001B') {
                stringEscapePending = true;
                return;
            }

            stringEscapePending = false;
        }

        if (c == '\u001B') {
            stringEscapePending = true;
        }
    }

    private void finishStringControl() {
        stringControlMode = STRING_NONE;
        stringEscapePending = false;
    }

    private void processEscape(char c) {

        if (!csiMode) {

            if (escapeIntermediate) {
                escapeIntermediate = false;
                finishEscape();
                return;
            }

            if (escapeBuffer.length() == 0) {
                switch (c) {
                    case '[':
                        csiMode = true;
                        return;

                    case ']':
                        stringControlMode = STRING_OSC;
                        finishEscape();
                        return;

                    case 'P':
                        stringControlMode = STRING_DCS;
                        finishEscape();
                        return;

                    case '_':
                        stringControlMode = STRING_APC;
                        finishEscape();
                        return;

                    case '^':
                        stringControlMode = STRING_PM;
                        finishEscape();
                        return;

                    case 'X':
                        stringControlMode = STRING_SOS;
                        finishEscape();
                        return;

                    case '7':
                        saveCursor();
                        finishEscape();
                        return;

                    case '8':
                        restoreCursor();
                        finishEscape();
                        return;

                    case 'D':
                        pendingWrap = false;
                        lineFeed();
                        finishEscape();
                        return;

                    case 'M':
                        reverseIndex();
                        finishEscape();
                        return;

                    case 'E':
                        cursorX = 0;
                        pendingWrap = false;
                        lineFeed();
                        finishEscape();
                        return;

                    case 'c':
                        resetTerminal();
                        finishEscape();
                        return;

                    case '=':
                        applicationKeypadMode = true;
                        finishEscape();
                        return;

                    case '>':
                        applicationKeypadMode = false;
                        finishEscape();
                        return;

                    case 'H':
                        finishEscape();
                        return;

                    case '(':
                    case ')':
                    case '*':
                    case '+':
                    case '#':
                    case '%':
                        escapeIntermediate = true;
                        return;

                    default:
                        finishEscape();
                        return;
                }
            }
        }

        if (csiMode) {
            if (c >= 0x40 && c <= 0x7E) {
                escapeBuffer.append(c);
                executeCsi(escapeBuffer.toString());
                finishEscape();

            } else if (c >= 0x20 && c <= 0x3F) {
                escapeBuffer.append(c);

                if (escapeBuffer.length() > 128) {
                    finishEscape();
                }

            } else {
                finishEscape();
            }
        }
    }

    private void finishEscape() {
        escapeBuffer.setLength(0);
        escapeMode = false;
        csiMode = false;
        escapeIntermediate = false;
    }

    private void resetTerminal() {
        alternateMode = false;
        alternateScreen.clear();

        scrollback.clear();
        scrollOffset = 0;

        clearSelection();
        resetScreen();
        invalidate();
    }

    private void executeCsi(String sequence) {
        if (sequence.isEmpty()) {
            return;
        }

        char command = sequence.charAt(sequence.length() - 1);

        String parameters =
                sequence.substring(0, sequence.length() - 1);

        boolean privateMode = parameters.startsWith("?");

        if (privateMode) {
            parameters = parameters.substring(1);
        }

        String[] values = parameters.isEmpty()
                ? new String[0]
                : parameters.split(";", -1);

        int first = getParameter(values, 0, 1);

        int verticalMinimum = originMode ? scrollTop : 0;
        int verticalMaximum = originMode ? scrollBottom : rows - 1;

        switch (command) {
            case 'A':
                cursorY = Math.max(verticalMinimum, cursorY - first);
                pendingWrap = false;
                break;

            case 'B':
            case 'e':
                cursorY = Math.min(verticalMaximum, cursorY + first);
                pendingWrap = false;
                break;

            case 'C':
            case 'a':
                cursorX = Math.min(columns - 1, cursorX + first);
                pendingWrap = false;
                break;

            case 'D':
                cursorX = Math.max(0, cursorX - first);
                pendingWrap = false;
                break;

            case 'E':
                cursorY = Math.min(verticalMaximum, cursorY + first);
                cursorX = 0;
                pendingWrap = false;
                break;

            case 'F':
                cursorY = Math.max(verticalMinimum, cursorY - first);
                cursorX = 0;
                pendingWrap = false;
                break;

            case 'H':
            case 'f':
                cursorY = getParameter(values, 0, 1) - 1;
                cursorX = getParameter(values, 1, 1) - 1;

                if (originMode) {
                    cursorY += scrollTop;
                    cursorY = Math.max(
                            scrollTop,
                            Math.min(scrollBottom, cursorY)
                    );
                } else {
                    cursorY = Math.max(
                            0,
                            Math.min(rows - 1, cursorY)
                    );
                }

                cursorX = Math.max(0, Math.min(columns - 1, cursorX));
                pendingWrap = false;
                break;

            case 'J':
                clearDisplay(getParameter(values, 0, 0));
                pendingWrap = false;
                break;

            case 'K':
                clearLine(getParameter(values, 0, 0));
                pendingWrap = false;
                break;

            case 'X':
                eraseCharacters(first);
                pendingWrap = false;
                break;

            case '@':
                insertCharacters(first);
                pendingWrap = false;
                break;

            case 'P':
                deleteCharacters(first);
                pendingWrap = false;
                break;

            case 'L':
                insertLines(first);
                pendingWrap = false;
                break;

            case 'M':
                deleteLines(first);
                pendingWrap = false;
                break;

            case 'S':
                scrollRegionUp(first);
                break;

            case 'T':
                scrollRegionDown(first);
                break;

            case 'm':
                applyColors(values);
                break;

            case 's':
                saveCursor();
                break;

            case 'u':
                restoreCursor();
                break;

            case 'h':
            case 'l':
                if (privateMode) {
                    handlePrivateMode(values, command == 'h');
                }
                break;

            case 'G':
            case '`':
                cursorX = first - 1;
                pendingWrap = false;
                break;

            case 'd':
                cursorY = first - 1;

                if (originMode) {
                    cursorY += scrollTop;
                    cursorY = Math.max(
                            scrollTop,
                            Math.min(scrollBottom, cursorY)
                    );
                } else {
                    cursorY = Math.max(
                            0,
                            Math.min(rows - 1, cursorY)
                    );
                }

                pendingWrap = false;
                break;

            case 'r':
                setScrollRegion(
                        getParameter(values, 0, 1),
                        getParameter(values, 1, rows)
                );
                break;

            case 'n':
                sendStatusReport(first);
                break;

            case 'c':
                sendInput("\u001B[?1;2c");
                break;

            case 'g':
                break;

            default:
                break;
        }

        clampCursor();
        clampScrollOffset();
    }

    private int getParameter(
            String[] values,
            int index,
            int fallback
    ) {
        if (index >= values.length || values[index].isEmpty()) {
            return fallback;
        }

        try {
            int value = Integer.parseInt(values[index]);
            return value == 0 ? fallback : value;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void handlePrivateMode(
            String[] values,
            boolean enabled
    ) {
        for (String value : values) {
            try {
                int mode = Integer.parseInt(value);

                switch (mode) {
                    case 1:
                        applicationCursorMode = enabled;
                        break;

                    case 6:
                        originMode = enabled;
                        cursorX = 0;
                        cursorY = enabled ? scrollTop : 0;
                        pendingWrap = false;
                        break;

                    case 7:
                        autoWrapMode = enabled;
                        pendingWrap = false;
                        break;

                    case 25:
                        cursorVisible = enabled;
                        break;

                    case 47:
                    case 1047:
                    case 1049:
                        switchAlternateScreen(enabled);
                        break;

                    case 1048:
                        if (enabled) {
                            saveCursor();
                        } else {
                            restoreCursor();
                        }
                        break;

                    case 2004:
                        bracketedPasteMode = enabled;
                        break;

                    default:
                        break;
                }
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private void saveCursor() {
        savedCursorX = cursorX;
        savedCursorY = cursorY;

        savedForeground = foreground;
        savedBackground = background;
        savedBold = bold;
    }

    private void restoreCursor() {
        cursorX = savedCursorX;
        cursorY = savedCursorY;

        foreground = savedForeground;
        background = savedBackground;
        bold = savedBold;

        pendingWrap = false;
        clampCursor();
    }

    private void switchAlternateScreen(boolean enabled) {
        if (enabled && !alternateMode) {
            alternateSavedCursorX = cursorX;
            alternateSavedCursorY = cursorY;

            alternateScreen.clear();

            for (Cell[] line : screen) {
                alternateScreen.add(copyLine(line));
            }

            alternateMode = true;

            screen.clear();

            for (int i = 0; i < rows; i++) {
                screen.add(createEmptyLine());
            }

            cursorX = 0;
            cursorY = 0;
            scrollOffset = 0;
            pendingWrap = false;
            clearSelection();

        } else if (!enabled && alternateMode) {
            screen.clear();

            for (Cell[] line : alternateScreen) {
                screen.add(copyLine(line));
            }

            alternateScreen.clear();
            alternateMode = false;

            cursorX = alternateSavedCursorX;
            cursorY = alternateSavedCursorY;

            pendingWrap = false;

            clampCursor();
            clampScrollOffset();
            clearSelection();
        }
    }

    private void setScrollRegion(int top, int bottom) {
        int newTop = top - 1;
        int newBottom = bottom - 1;

        if (newTop >= 0
                && newBottom < rows
                && newTop < newBottom) {

            scrollTop = newTop;
            scrollBottom = newBottom;
        } else {
            scrollTop = 0;
            scrollBottom = rows - 1;
        }

        cursorX = 0;
        cursorY = originMode ? scrollTop : 0;
        pendingWrap = false;
    }

    private void scrollRegionUp(int count) {
        count = Math.max(1, Math.min(count, rows));

        boolean saveToHistory =
                !alternateMode
                        && scrollTop == 0
                        && scrollBottom == rows - 1;

        for (int n = 0; n < count; n++) {
            if (scrollTop < 0
                    || scrollBottom >= screen.size()
                    || scrollTop > scrollBottom) {
                return;
            }

            Cell[] removed = screen.remove(scrollTop);

            if (saveToHistory) {
                addToScrollback(removed);
            }

            screen.add(scrollBottom, createEmptyLine());
        }
    }

    private void addToScrollback(Cell[] line) {
        if (line == null) {
            return;
        }

        scrollback.add(line);

        if (scrollback.size() > MAX_SCROLLBACK_LINES) {
            scrollback.remove(0);
        }

        if (scrollOffset > 0) {
            scrollOffset = Math.min(
                    scrollOffset + 1,
                    scrollback.size()
            );
        }
    }

    private void scrollRegionDown(int count) {
        count = Math.max(1, Math.min(count, rows));

        for (int n = 0; n < count; n++) {
            if (scrollTop < 0
                    || scrollBottom >= screen.size()
                    || scrollTop > scrollBottom) {
                return;
            }

            screen.remove(scrollBottom);
            screen.add(scrollTop, createEmptyLine());
        }
    }

    private void insertLines(int count) {
        if (cursorY < scrollTop || cursorY > scrollBottom) {
            return;
        }

        count = Math.max(
                1,
                Math.min(count, scrollBottom - cursorY + 1)
        );

        for (int i = 0; i < count; i++) {
            screen.remove(scrollBottom);
            screen.add(cursorY, createEmptyLine());
        }
    }

    private void deleteLines(int count) {
        if (cursorY < scrollTop || cursorY > scrollBottom) {
            return;
        }

        count = Math.max(
                1,
                Math.min(count, scrollBottom - cursorY + 1)
        );

        for (int i = 0; i < count; i++) {
            screen.remove(cursorY);
            screen.add(scrollBottom, createEmptyLine());
        }
    }

    private void insertCharacters(int count) {
        Cell[] line = screen.get(cursorY);

        count = Math.max(1, Math.min(count, columns - cursorX));

        for (int x = columns - 1; x >= cursorX + count; x--) {
            line[x] = copyCell(line[x - count]);
        }

        for (int x = cursorX; x < cursorX + count; x++) {
            line[x] = new Cell();
        }

        normalizeLine(line);
    }

    private void deleteCharacters(int count) {
        Cell[] line = screen.get(cursorY);

        count = Math.max(1, Math.min(count, columns - cursorX));

        for (int x = cursorX; x < columns - count; x++) {
            line[x] = copyCell(line[x + count]);
        }

        for (int x = columns - count; x < columns; x++) {
            line[x] = new Cell();
        }

        normalizeLine(line);
    }

    private void eraseCharacters(int count) {
        Cell[] line = screen.get(cursorY);

        count = Math.max(1, Math.min(count, columns - cursorX));

        for (int x = cursorX; x < cursorX + count; x++) {
            clearWideCharacterAt(line, x);
        }

        normalizeLine(line);
    }

    private Cell copyCell(Cell source) {
        Cell cell = new Cell();

        cell.value = source.value;
        cell.foreground = source.foreground;
        cell.background = source.background;
        cell.bold = source.bold;
        cell.width = source.width;
        cell.continuation = source.continuation;

        return cell;
    }

    private Cell[] copyLine(Cell[] original) {
        Cell[] copy = new Cell[columns];

        for (int i = 0; i < columns; i++) {
            if (i < original.length && original[i] != null) {
                copy[i] = copyCell(original[i]);
            } else {
                copy[i] = new Cell();
            }
        }

        normalizeLine(copy);
        return copy;
    }

    private List<Cell[]> resizeBuffer(
            List<Cell[]> original,
            int newColumns,
            int newRows
    ) {
        List<Cell[]> resized = new ArrayList<>();

        for (int y = 0; y < newRows; y++) {
            Cell[] line = new Cell[newColumns];

            for (int x = 0; x < newColumns; x++) {
                if (y < original.size()
                        && x < original.get(y).length
                        && original.get(y)[x] != null) {

                    line[x] = copyCell(original.get(y)[x]);
                } else {
                    line[x] = new Cell();
                }
            }

            normalizeLine(line);
            resized.add(line);
        }

        return resized;
    }

    private List<Cell[]> resizeHistory(
            List<Cell[]> original,
            int newColumns
    ) {
        List<Cell[]> resized = new ArrayList<>();

        for (Cell[] oldLine : original) {
            Cell[] line = new Cell[newColumns];

            for (int x = 0; x < newColumns; x++) {
                if (x < oldLine.length && oldLine[x] != null) {
                    line[x] = copyCell(oldLine[x]);
                } else {
                    line[x] = new Cell();
                }
            }

            normalizeLine(line);
            resized.add(line);
        }

        return resized;
    }

    private void resizeTerminal(int newColumns, int newRows) {
        if (newColumns < 1 || newRows < 1) {
            return;
        }

        if (newColumns == columns && newRows == rows) {
            return;
        }

        List<Cell[]> resizedScreen =
                resizeBuffer(screen, newColumns, newRows);

        List<Cell[]> resizedAlternate = null;

        if (alternateMode) {
            resizedAlternate = resizeBuffer(
                    alternateScreen,
                    newColumns,
                    newRows
            );
        }

        List<Cell[]> resizedHistory =
                resizeHistory(scrollback, newColumns);

        screen.clear();
        screen.addAll(resizedScreen);

        if (alternateMode && resizedAlternate != null) {
            alternateScreen.clear();
            alternateScreen.addAll(resizedAlternate);
        }

        scrollback.clear();
        scrollback.addAll(resizedHistory);

        columns = newColumns;
        rows = newRows;

        cursorX = Math.min(cursorX, columns - 1);
        cursorY = Math.min(cursorY, rows - 1);

        savedCursorX = Math.min(savedCursorX, columns - 1);
        savedCursorY = Math.min(savedCursorY, rows - 1);

        alternateSavedCursorX =
                Math.min(alternateSavedCursorX, columns - 1);

        alternateSavedCursorY =
                Math.min(alternateSavedCursorY, rows - 1);

        scrollTop = Math.min(scrollTop, rows - 1);
        scrollBottom = Math.min(scrollBottom, rows - 1);

        if (scrollTop >= scrollBottom) {
            scrollTop = 0;
            scrollBottom = rows - 1;
        }

        pendingWrap = false;

        clearSelection();
        clampCursor();
        clampScrollOffset();
        invalidate();

        if (sizeChangedListener != null) {
            sizeChangedListener.onTerminalSizeChanged(
                    columns,
                    rows
            );
        }
    }

    private void clampCursor() {
        cursorX = Math.max(0, Math.min(columns - 1, cursorX));
        cursorY = Math.max(0, Math.min(rows - 1, cursorY));
    }

    private void clampScrollOffset() {
        if (alternateMode) {
            scrollOffset = 0;
        } else {
            scrollOffset = Math.max(
                    0,
                    Math.min(scrollback.size(), scrollOffset)
            );
        }
    }

    private void scrollHistory(int lines) {
        if (alternateMode || scrollback.isEmpty()) {
            return;
        }

        scrollOffset = Math.max(
                0,
                Math.min(scrollback.size(), scrollOffset + lines)
        );

        clearSelection();
        invalidate();
    }

    private Cell[] getVisibleLine(int row) {
        if (alternateMode || scrollOffset == 0) {
            return screen.get(row);
        }

        int totalLines = scrollback.size() + screen.size();

        int start = totalLines - rows - scrollOffset;

        if (start < 0) {
            start = 0;
        }

        int position = start + row;

        if (position < scrollback.size()) {
            return scrollback.get(position);
        }

        int screenIndex = position - scrollback.size();

        if (screenIndex >= 0 && screenIndex < screen.size()) {
            return screen.get(screenIndex);
        }

        return createEmptyLine();
    }

    /*
     * ED (Erase in Display):
     * 0 = borrar desde el cursor hasta el final.
     * 1 = borrar desde el principio hasta el cursor.
     * 2 = borrar toda la pantalla, conservando el cursor.
     * 3 = borrar el historial de desplazamiento.
     */
    private void clearDisplay(int mode) {

        // ED 3: borrar solamente el historial.
        // La pantalla visible debe permanecer intacta.
        if (mode == 3) {
            scrollback.clear();
            scrollOffset = 0;
            return;
        }

        // ED 2: borrar toda la pantalla visible.
        // No se modifica la posición del cursor.
        if (mode == 2) {
            for (int i = 0; i < rows; i++) {
                screen.set(i, createEmptyLine());
            }

            return;
        }

        // ED 0: borrar desde el cursor hasta el final.
        if (mode == 0) {
            clearLine(0);

            for (int i = cursorY + 1; i < rows; i++) {
                screen.set(i, createEmptyLine());
            }

        // ED 1: borrar desde el principio hasta el cursor.
        } else if (mode == 1) {
            for (int i = 0; i < cursorY; i++) {
                screen.set(i, createEmptyLine());
            }

            clearLine(1);
        }
    }

    private void clearLine(int mode) {
        Cell[] line = screen.get(cursorY);

        int start = 0;
        int end = columns - 1;

        if (mode == 0) {
            start = cursorX;
        } else if (mode == 1) {
            end = cursorX;
        } else if (mode != 2) {
            return;
        }

        for (int i = start; i <= end; i++) {
            clearWideCharacterAt(line, i);
        }

        normalizeLine(line);
    }

    private void sendStatusReport(int mode) {
        if (mode == 5) {
            sendInput("\u001B[0n");

        } else if (mode == 6) {
            sendInput(
                    "\u001B["
                            + (cursorY + 1)
                            + ";"
                            + (cursorX + 1)
                            + "R"
            );
        }
    }

    private void applyColors(String[] values) {
        if (values.length == 0) {
            resetColors();
            return;
        }

        for (int i = 0; i < values.length; i++) {
            int code = parseColorNumber(values[i], 0);

            if (code == 0) {
                resetColors();

            } else if (code == 1) {
                bold = true;

            } else if (code == 22) {
                bold = false;

            } else if (code >= 30 && code <= 37) {
                foreground = palette[code - 30];

            } else if (code >= 40 && code <= 47) {
                background = palette[code - 40];

            } else if (code >= 90 && code <= 97) {
                foreground = palette[code - 90 + 8];

            } else if (code >= 100 && code <= 107) {
                background = palette[code - 100 + 8];

            } else if (code == 39) {
                foreground = Color.rgb(220, 220, 220);

            } else if (code == 49) {
                background = Color.BLACK;

            } else if (code == 38 || code == 48) {

                boolean foregroundColor = code == 38;

                if (i + 1 >= values.length) {
                    continue;
                }

                int colorMode = parseColorNumber(values[i + 1], -1);

                if (colorMode == 5 && i + 2 < values.length) {
                    int colorIndex =
                            parseColorNumber(values[i + 2], -1);

                    if (colorIndex >= 0 && colorIndex <= 255) {
                        int color = get256Color(colorIndex);

                        if (foregroundColor) {
                            foreground = color;
                        } else {
                            background = color;
                        }
                    }

                    i += 2;

                } else if (colorMode == 2 && i + 4 < values.length) {
                    int red = parseColorNumber(values[i + 2], -1);
                    int green = parseColorNumber(values[i + 3], -1);
                    int blue = parseColorNumber(values[i + 4], -1);

                    if (isValidRgb(red, green, blue)) {
                        int color = Color.rgb(red, green, blue);

                        if (foregroundColor) {
                            foreground = color;
                        } else {
                            background = color;
                        }
                    }

                    i += 4;
                }
            }
        }
    }

    private int parseColorNumber(String value, int fallback) {
        if (value == null || value.isEmpty()) {
            return fallback;
        }

        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private boolean isValidRgb(int red, int green, int blue) {
        return red >= 0 && red <= 255
                && green >= 0 && green <= 255
                && blue >= 0 && blue <= 255;
    }

    private int get256Color(int index) {
        if (index < 16) {
            return palette[index];
        }

        if (index <= 231) {
            int value = index - 16;

            int redIndex = value / 36;
            int greenIndex = (value % 36) / 6;
            int blueIndex = value % 6;

            int[] levels = {
                    0, 95, 135, 175, 215, 255
            };

            return Color.rgb(
                    levels[redIndex],
                    levels[greenIndex],
                    levels[blueIndex]
            );
        }

        int gray = 8 + (index - 232) * 10;

        return Color.rgb(gray, gray, gray);
    }

    private void resetColors() {
        foreground = Color.rgb(220, 220, 220);
        background = Color.BLACK;
        bold = false;
    }

    private boolean isCellSelected(int x, int y) {
        if (!selectionMode
                || selectionStart < 0
                || selectionEnd < 0) {
            return false;
        }

        int position = y * columns + x;
        int start = Math.min(selectionStart, selectionEnd);
        int end = Math.max(selectionStart, selectionEnd);

        return position >= start && position <= end;
    }

    private void drawSelection(Canvas canvas, int x, int y) {
        if (!isCellSelected(x, y)) {
            return;
        }

        backgroundPaint.setColor(Color.rgb(45, 92, 145));

        float left = x * characterWidth;
        float top = y * characterHeight;

        canvas.drawRect(
                left,
                top,
                left + characterWidth,
                top + characterHeight,
                backgroundPaint
        );
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        canvas.drawColor(Color.BLACK);

        if (characterWidth <= 0 || characterHeight <= 0) {
            return;
        }

        for (int y = 0; y < rows; y++) {
            Cell[] line = getVisibleLine(y);

            for (int x = 0; x < columns; x++) {
                Cell cell = line[x];

                if (cell == null) {
                    continue;
                }

                float left = x * characterWidth;
                float top = y * characterHeight;

                if (cell.background != Color.BLACK) {
                    backgroundPaint.setColor(cell.background);

                    canvas.drawRect(
                            left,
                            top,
                            left + characterWidth,
                            top + characterHeight,
                            backgroundPaint
                    );
                }

                drawSelection(canvas, x, y);

                if (cell.continuation) {
                    continue;
                }

                if (!cell.value.equals(" ")) {
                    paint.setColor(cell.foreground);
                    paint.setFakeBoldText(cell.bold);

                    canvas.drawText(
                            cell.value,
                            left,
                            top + textSize,
                            paint
                    );
                }
            }
        }

        paint.setFakeBoldText(false);

        if (scrollOffset == 0
                && cursorVisible
                && isFocused()
                && !selectionMode) {

            paint.setColor(Color.WHITE);

            float left = cursorX * characterWidth;
            float top = cursorY * characterHeight;

            canvas.drawRect(
                    left,
                    top,
                    left + characterWidth,
                    top + 2,
                    paint
            );
        }
    }

    @Override
    protected void onSizeChanged(
            int w,
            int h,
            int oldw,
            int oldh
    ) {
        super.onSizeChanged(w, h, oldw, oldh);

        if (characterWidth <= 0 || characterHeight <= 0) {
            return;
        }

        int newColumns = Math.max(
                1,
                (int) (w / characterWidth)
        );

        int newRows = Math.max(
                1,
                (int) (h / characterHeight)
        );

        resizeTerminal(newColumns, newRows);
    }

    private int getCellX(float x) {
        if (characterWidth <= 0) {
            return 0;
        }

        return Math.max(
                0,
                Math.min(columns - 1, (int) (x / characterWidth))
        );
    }

    private int getCellY(float y) {
        if (characterHeight <= 0) {
            return 0;
        }

        return Math.max(
                0,
                Math.min(rows - 1, (int) (y / characterHeight))
        );
    }

    private int getCellPosition(float x, float y) {
        return getCellY(y) * columns + getCellX(x);
    }

    private void startSelection(float x, float y) {
        if (alternateMode) {
            return;
        }

        selectionMode = true;
        selectionStart = getCellPosition(touchDownX, touchDownY);
        selectionEnd = getCellPosition(x, y);

        touchMoved = true;
        invalidate();
    }

    private void updateSelection(float x, float y) {
        if (!selectionMode) {
            return;
        }

        selectionEnd = getCellPosition(x, y);
        invalidate();
    }

    private void clearSelection() {
        boolean hadSelection = selectionMode
                || selectionStart >= 0
                || selectionEnd >= 0;

        selectionMode = false;
        selectionStart = -1;
        selectionEnd = -1;

        if (hadSelection) {
            invalidate();
        }
    }

    private void copySelection() {
        if (!selectionMode
                || selectionStart < 0
                || selectionEnd < 0) {
            return;
        }

        int start = Math.min(selectionStart, selectionEnd);
        int end = Math.max(selectionStart, selectionEnd);

        int startRow = start / columns;
        int endRow = end / columns;

        StringBuilder result = new StringBuilder();

        for (int y = startRow; y <= endRow; y++) {
            Cell[] line = getVisibleLine(y);

            int firstColumn = (y == startRow)
                    ? start % columns : 0;

            int lastColumn = (y == endRow)
                    ? end % columns : columns - 1;

            // Si la selección empieza en la segunda celda
            // de un carácter ancho, incluir su primera celda.
            if (firstColumn > 0
                    && firstColumn < line.length
                    && line[firstColumn] != null
                    && line[firstColumn].continuation) {
                firstColumn--;
            }

            StringBuilder lineText = new StringBuilder();

            for (int x = firstColumn; x <= lastColumn; x++) {
                Cell cell = line[x];

                if (cell == null || cell.continuation) {
                    continue;
                }

                lineText.append(cell.value);
            }

            int length = lineText.length();

            while (length > 0
                    && lineText.charAt(length - 1) == ' ') {
                length--;
            }

            if (length > 0) {
                result.append(lineText, 0, length);
            }

            if (y < endRow) {
                result.append('\n');
            }
        }

        String selectedText = result.toString();

        if (selectedText.trim().isEmpty()) {
            return;
        }

        ClipboardManager clipboard =
                (ClipboardManager) getContext()
                        .getSystemService(Context.CLIPBOARD_SERVICE);

        if (clipboard == null) {
            return;
        }

        try {
            clipboard.setPrimaryClip(
                    ClipData.newPlainText(
                            "SSH terminal",
                            selectedText
                    )
            );

            Toast.makeText(
                    getContext(),
                    "Texto copiado",
                    Toast.LENGTH_SHORT
            ).show();

        } catch (Exception ignored) {
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getAction()) {

            case MotionEvent.ACTION_DOWN:
                touchDownX = event.getX();
                touchDownY = event.getY();
                lastTouchY = touchDownY;
                touchRemainder = 0;
                touchMoved = false;

                clearSelection();
                requestFocus();
                return true;

            case MotionEvent.ACTION_MOVE:
                float currentX = event.getX();
                float currentY = event.getY();

                long heldTime =
                        event.getEventTime() - event.getDownTime();

                float totalMovement = (float) Math.sqrt(
                        Math.pow(currentX - touchDownX, 2)
                                + Math.pow(currentY - touchDownY, 2)
                );

                if (!selectionMode
                        && heldTime >= ViewConfiguration.getLongPressTimeout()
                        && !alternateMode) {

                    startSelection(currentX, currentY);
                }

                if (selectionMode) {
                    updateSelection(currentX, currentY);
                    lastTouchY = currentY;
                    return true;
                }

                if (totalMovement > TOUCH_THRESHOLD) {
                    touchMoved = true;
                }

                if (touchMoved && !alternateMode) {
                    float delta = lastTouchY - currentY;

                    touchRemainder += delta;

                    if (characterHeight > 0) {
                        int lines = (int) (
                                touchRemainder / characterHeight
                        );

                        if (lines != 0) {
                            scrollHistory(lines);
                            touchRemainder -= lines * characterHeight;
                        }
                    }
                }

                lastTouchY = currentY;
                return true;

            case MotionEvent.ACTION_UP:
                long pressDuration =
                        event.getEventTime() - event.getDownTime();

                if (!selectionMode
                        && !touchMoved
                        && pressDuration >= ViewConfiguration.getLongPressTimeout()
                        && !alternateMode) {

                    startSelection(event.getX(), event.getY());
                }

                if (selectionMode) {
                    updateSelection(event.getX(), event.getY());
                    copySelection();

                } else if (!touchMoved) {
                    showKeyboard();
                }

                performClick();
                return true;

            case MotionEvent.ACTION_CANCEL:
                touchMoved = false;
                clearSelection();
                invalidate();
                return true;

            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void showKeyboard() {
        InputMethodManager imm =
                (InputMethodManager) getContext()
                        .getSystemService(Context.INPUT_METHOD_SERVICE);

        if (imm != null) {
            imm.showSoftInput(
                    this,
                    InputMethodManager.SHOW_IMPLICIT
            );
        }
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(
            EditorInfo outAttrs
    ) {
        outAttrs.inputType =
                android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;

        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI;

        return new BaseInputConnection(this, false) {

            @Override
            public boolean commitText(
                    CharSequence text,
                    int newCursorPosition
            ) {
                if (text != null && text.length() > 0) {
                    clearSelection();
                    sendInput(text.toString());
                }
                return true;
            }

            @Override
            public boolean deleteSurroundingText(
                    int beforeLength,
                    int afterLength
            ) {
                if (beforeLength > 0) {
                    clearSelection();
                    sendInput("\u007F");
                }
                return true;
            }

            @Override
            public boolean deleteSurroundingTextInCodePoints(
                    int beforeLength,
                    int afterLength
            ) {
                if (beforeLength > 0) {
                    clearSelection();
                    sendInput("\u007F");
                }
                return true;
            }

            @Override
            public boolean performContextMenuAction(int id) {
                if (id == android.R.id.paste) {
                    pasteFromClipboard();
                    return true;
                }

                if (id == android.R.id.copy) {
                    copySelection();
                    return true;
                }

                return super.performContextMenuAction(id);
            }

            @Override
            public boolean sendKeyEvent(KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    handleKey(event);
                }

                return true;
            }
        };
    }

    private void pasteFromClipboard() {
        ClipboardManager clipboard =
                (ClipboardManager) getContext()
                        .getSystemService(Context.CLIPBOARD_SERVICE);

        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            return;
        }

        ClipData clip = clipboard.getPrimaryClip();

        if (clip == null || clip.getItemCount() == 0) {
            return;
        }

        CharSequence pastedText;

        try {
            pastedText = clip.getItemAt(0).coerceToText(getContext());
        } catch (Exception e) {
            return;
        }

        if (pastedText == null || pastedText.length() == 0) {
            return;
        }

        clearSelection();

        String text = pastedText.toString();

        if (bracketedPasteMode) {
            sendInput("\u001B[200~" + text + "\u001B[201~");
        } else {
            sendInput(text);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        handleKey(event);
        return true;
    }

    private String getKeypadInput(int keyCode) {

        switch (keyCode) {
            case KeyEvent.KEYCODE_NUMPAD_0:
                return applicationKeypadMode ? "\u001BOp" : "0";

            case KeyEvent.KEYCODE_NUMPAD_1:
                return applicationKeypadMode ? "\u001BOq" : "1";

            case KeyEvent.KEYCODE_NUMPAD_2:
                return applicationKeypadMode ? "\u001BOr" : "2";

            case KeyEvent.KEYCODE_NUMPAD_3:
                return applicationKeypadMode ? "\u001BOs" : "3";

            case KeyEvent.KEYCODE_NUMPAD_4:
                return applicationKeypadMode ? "\u001BOt" : "4";

            case KeyEvent.KEYCODE_NUMPAD_5:
                return applicationKeypadMode ? "\u001BOu" : "5";

            case KeyEvent.KEYCODE_NUMPAD_6:
                return applicationKeypadMode ? "\u001BOv" : "6";

            case KeyEvent.KEYCODE_NUMPAD_7:
                return applicationKeypadMode ? "\u001BOw" : "7";

            case KeyEvent.KEYCODE_NUMPAD_8:
                return applicationKeypadMode ? "\u001BOx" : "8";

            case KeyEvent.KEYCODE_NUMPAD_9:
                return applicationKeypadMode ? "\u001BOy" : "9";

            case KeyEvent.KEYCODE_NUMPAD_DOT:
                return applicationKeypadMode ? "\u001BOn" : ".";

            case KeyEvent.KEYCODE_NUMPAD_DIVIDE:
                return applicationKeypadMode ? "\u001BOo" : "/";

            case KeyEvent.KEYCODE_NUMPAD_MULTIPLY:
                return applicationKeypadMode ? "\u001BOj" : "*";

            case KeyEvent.KEYCODE_NUMPAD_SUBTRACT:
                return applicationKeypadMode ? "\u001BOm" : "-";

            case KeyEvent.KEYCODE_NUMPAD_ADD:
                return applicationKeypadMode ? "\u001BOk" : "+";

            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                return applicationKeypadMode ? "\u001BOM" : "\r";

            case KeyEvent.KEYCODE_NUMPAD_COMMA:
                return applicationKeypadMode ? "\u001BOl" : ",";

            case KeyEvent.KEYCODE_NUMPAD_EQUALS:
                return applicationKeypadMode ? "\u001BOX" : "=";

            default:
                return null;
        }
    }

    /*
     * Codificación de modificadores xterm:
     * Shift = 1
     * Alt   = 2
     * Ctrl  = 4
     *
     * El valor transmitido es 1 + la suma de modificadores.
     */
    private int getModifierParameter(KeyEvent event) {
        int modifier = 1;

        if (event.isShiftPressed()) {
            modifier += 1;
        }

        if (event.isAltPressed()) {
            modifier += 2;
        }

        if (event.isCtrlPressed()) {
            modifier += 4;
        }

        return modifier;
    }

    private boolean hasModifiers(KeyEvent event) {
        return event.isShiftPressed()
                || event.isAltPressed()
                || event.isCtrlPressed();
    }

    /*
     * Secuencias CSI para flechas, Inicio y Fin.
     */
    private String getModifiedCursorSequence(
            char finalCharacter,
            KeyEvent event
    ) {
        if (!hasModifiers(event)) {
            return null;
        }

        int modifier = getModifierParameter(event);

        return "\u001B[1;" + modifier + finalCharacter;
    }

    /*
     * Secuencias de teclas de función F1-F4.
     */
    private String getModifiedFunctionSequence(
            char finalCharacter,
            KeyEvent event
    ) {
        if (!hasModifiers(event)) {
            return null;
        }

        int modifier = getModifierParameter(event);

        return "\u001B[1;" + modifier + finalCharacter;
    }

    /*
     * Secuencias de teclas de función F5-F12.
     */
    private String getModifiedTildeSequence(
            int number,
            KeyEvent event
    ) {
        if (!hasModifiers(event)) {
            return null;
        }

        int modifier = getModifierParameter(event);

        return "\u001B[" + number + ";" + modifier + "~";
    }

    private void handleKey(KeyEvent event) {
        int keyCode = event.getKeyCode();
        int unicode = event.getUnicodeChar();

        boolean ctrl = event.isCtrlPressed();
        boolean alt = event.isAltPressed();
        boolean shift = event.isShiftPressed();

        String value = getKeypadInput(keyCode);

        if (value == null) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_ENTER:
                    value = "\r";
                    break;

                case KeyEvent.KEYCODE_DEL:
                    value = "\u007F";
                    break;

                case KeyEvent.KEYCODE_FORWARD_DEL:
                    value = "\u001B[3~";
                    break;

                case KeyEvent.KEYCODE_TAB:
                    value = shift ? "\u001B[Z" : "\t";
                    break;

                case KeyEvent.KEYCODE_DPAD_UP:
                    value = getModifiedCursorSequence('A', event);

                    if (value == null) {
                        value = applicationCursorMode
                                ? "\u001BOA" : "\u001B[A";
                    }
                    break;

                case KeyEvent.KEYCODE_DPAD_DOWN:
                    value = getModifiedCursorSequence('B', event);

                    if (value == null) {
                        value = applicationCursorMode
                                ? "\u001BOB" : "\u001B[B";
                    }
                    break;

                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    value = getModifiedCursorSequence('C', event);

                    if (value == null) {
                        value = applicationCursorMode
                                ? "\u001BOC" : "\u001B[C";
                    }
                    break;

                case KeyEvent.KEYCODE_DPAD_LEFT:
                    value = getModifiedCursorSequence('D', event);

                    if (value == null) {
                        value = applicationCursorMode
                                ? "\u001BOD" : "\u001B[D";
                    }
                    break;

                case KeyEvent.KEYCODE_MOVE_HOME:
                    value = getModifiedCursorSequence('H', event);

                    if (value == null) {
                        value = applicationCursorMode
                                ? "\u001BOH" : "\u001B[H";
                    }
                    break;

                case KeyEvent.KEYCODE_MOVE_END:
                    value = getModifiedCursorSequence('F', event);

                    if (value == null) {
                        value = applicationCursorMode
                                ? "\u001BOF" : "\u001B[F";
                    }
                    break;

                case KeyEvent.KEYCODE_PAGE_UP:
                    value = getModifiedTildeSequence(5, event);

                    if (value == null) {
                        value = "\u001B[5~";
                    }
                    break;

                case KeyEvent.KEYCODE_PAGE_DOWN:
                    value = getModifiedTildeSequence(6, event);

                    if (value == null) {
                        value = "\u001B[6~";
                    }
                    break;

                case KeyEvent.KEYCODE_INSERT:
                    value = getModifiedTildeSequence(2, event);

                    if (value == null) {
                        value = "\u001B[2~";
                    }
                    break;

                case KeyEvent.KEYCODE_ESCAPE:
                    value = "\u001B";
                    break;

                case KeyEvent.KEYCODE_F1:
                    value = getModifiedFunctionSequence('P', event);

                    if (value == null) {
                        value = "\u001BOP";
                    }
                    break;

                case KeyEvent.KEYCODE_F2:
                    value = getModifiedFunctionSequence('Q', event);

                    if (value == null) {
                        value = "\u001BOQ";
                    }
                    break;

                case KeyEvent.KEYCODE_F3:
                    value = getModifiedFunctionSequence('R', event);

                    if (value == null) {
                        value = "\u001BOR";
                    }
                    break;

                case KeyEvent.KEYCODE_F4:
                    value = getModifiedFunctionSequence('S', event);

                    if (value == null) {
                        value = "\u001BOS";
                    }
                    break;

                case KeyEvent.KEYCODE_F5:
                    value = getModifiedTildeSequence(15, event);

                    if (value == null) {
                        value = "\u001B[15~";
                    }
                    break;

                case KeyEvent.KEYCODE_F6:
                    value = getModifiedTildeSequence(17, event);

                    if (value == null) {
                        value = "\u001B[17~";
                    }
                    break;

                case KeyEvent.KEYCODE_F7:
                    value = getModifiedTildeSequence(18, event);

                    if (value == null) {
                        value = "\u001B[18~";
                    }
                    break;

                case KeyEvent.KEYCODE_F8:
                    value = getModifiedTildeSequence(19, event);

                    if (value == null) {
                        value = "\u001B[19~";
                    }
                    break;

                case KeyEvent.KEYCODE_F9:
                    value = getModifiedTildeSequence(20, event);

                    if (value == null) {
                        value = "\u001B[20~";
                    }
                    break;

                case KeyEvent.KEYCODE_F10:
                    value = getModifiedTildeSequence(21, event);

                    if (value == null) {
                        value = "\u001B[21~";
                    }
                    break;

                case KeyEvent.KEYCODE_F11:
                    value = getModifiedTildeSequence(23, event);

                    if (value == null) {
                        value = "\u001B[23~";
                    }
                    break;

                case KeyEvent.KEYCODE_F12:
                    value = getModifiedTildeSequence(24, event);

                    if (value == null) {
                        value = "\u001B[24~";
                    }
                    break;

                default:
                    if (ctrl) {
                        int character = unicode;

                        if (character >= 'a' && character <= 'z') {
                            character = character - 'a' + 1;

                        } else if (character >= 'A' && character <= 'Z') {
                            character = character - 'A' + 1;

                        } else {
                            switch (character) {
                                case ' ':
                                case '2':
                                    character = 0;
                                    break;

                                case '[':
                                    character = 27;
                                    break;

                                case '\\':
                                    character = 28;
                                    break;

                                case ']':
                                    character = 29;
                                    break;

                                case '^':
                                    character = 30;
                                    break;

                                case '_':
                                    character = 31;
                                    break;

                                default:
                                    character = -1;
                                    break;
                            }
                        }

                        if (character >= 0 && character <= 31) {
                            value = String.valueOf((char) character);
                        }

                    } else if (unicode != 0) {
                        value = new String(Character.toChars(unicode));
                    }

                    break;
            }
        }

        if (value != null) {
            clearSelection();

            /*
             * Las secuencias modificadas ya incluyen sus propios
             * códigos de control. No se antepone otro ESC.
             */
            if (alt && !ctrl
                    && !value.startsWith("\u001B")) {
                value = "\u001B" + value;
            }

            sendInput(value);
        }
    }

    private void sendInput(String value) {
        if (inputListener != null
                && value != null
                && !value.isEmpty()) {

            inputListener.onInput(value);
        }
    }
}
