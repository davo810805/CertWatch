
package com.certwatch.net.ui;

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
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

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
        char value = ' ';
        int foreground = Color.rgb(220, 220, 220);
        int background = Color.BLACK;
        boolean bold;
    }

    private static final int MAX_SCROLLBACK_LINES = 2000;
    private static final int TOUCH_SLOP_DP = 12;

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

    private float characterWidth;
    private float characterHeight;
    private float textSize = 16f;

    // Cero significa que se muestra la salida actual.
    private int scrollOffset;

    // Control de desplazamiento táctil.
    private float touchDownY;
    private float lastTouchY;
    private float accumulatedTouch;
    private boolean touchMoved;

    private final StringBuilder escapeBuffer = new StringBuilder();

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

            invalidate();
        });
    }

    // Limpia la pantalla actual, pero conserva el historial.
    public void clear() {
        post(() -> {
            resetScreen();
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

        escapeMode = false;
        csiMode = false;
        escapeIntermediate = false;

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
        if (escapeMode) {
            processEscape(c);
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
                return;

            case '\n':
            case '\u000B':
            case '\u000C':
                lineFeed();
                return;

            case '\b':
                cursorX = Math.max(0, cursorX - 1);
                return;

            case '\t':
                cursorX = Math.min(
                        columns - 1,
                        ((cursorX / 8) + 1) * 8
                );
                return;

            case '\u0007':
                return;

            default:
                if (c >= 32 && c != 127) {
                    putCharacter(c);
                }
        }
    }

    private void putCharacter(char c) {
        if (cursorX >= columns) {
            cursorX = 0;
            lineFeed();
        }

        Cell cell = screen.get(cursorY)[cursorX];

        cell.value = c;
        cell.foreground = foreground;
        cell.background = background;
        cell.bold = bold;

        cursorX++;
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
    }

    private void processEscape(char c) {
        if (!csiMode) {
            if (escapeIntermediate) {
                escapeIntermediate = false;
                escapeMode = false;
                escapeBuffer.setLength(0);
                return;
            }

            if (escapeBuffer.length() == 0) {
                switch (c) {
                    case '[':
                        csiMode = true;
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
                        lineFeed();
                        finishEscape();
                        return;

                    case 'M':
                        reverseIndex();
                        finishEscape();
                        return;

                    case 'E':
                        cursorX = 0;
                        lineFeed();
                        finishEscape();
                        return;

                    case 'c':
                        resetTerminal();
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

        // Un reinicio completo del terminal también reinicia el historial.
        scrollback.clear();
        scrollOffset = 0;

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

        switch (command) {
            case 'A':
                cursorY = Math.max(0, cursorY - first);
                break;

            case 'B':
            case 'e':
                cursorY = Math.min(rows - 1, cursorY + first);
                break;

            case 'C':
            case 'a':
                cursorX = Math.min(columns - 1, cursorX + first);
                break;

            case 'D':
                cursorX = Math.max(0, cursorX - first);
                break;

            case 'E':
                cursorY = Math.min(rows - 1, cursorY + first);
                cursorX = 0;
                break;

            case 'F':
                cursorY = Math.max(0, cursorY - first);
                cursorX = 0;
                break;

            case 'H':
            case 'f':
                cursorY = getParameter(values, 0, 1) - 1;
                cursorX = getParameter(values, 1, 1) - 1;
                break;

            case 'J':
                clearDisplay(getParameter(values, 0, 0));
                break;

            case 'K':
                clearLine(getParameter(values, 0, 0));
                break;

            case 'X':
                eraseCharacters(first);
                break;

            case '@':
                insertCharacters(first);
                break;

            case 'P':
                deleteCharacters(first);
                break;

            case 'L':
                insertLines(first);
                break;

            case 'M':
                deleteLines(first);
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
                break;

            case 'd':
                cursorY = first - 1;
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

        } else if (!enabled && alternateMode) {
            screen.clear();

            for (Cell[] line : alternateScreen) {
                screen.add(copyLine(line));
            }

            alternateScreen.clear();
            alternateMode = false;

            cursorX = alternateSavedCursorX;
            cursorY = alternateSavedCursorY;

            clampCursor();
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
        cursorY = 0;
    }

    private void scrollRegionUp(int count) {
        count = Math.max(1, Math.min(count, rows));

        for (int n = 0; n < count; n++) {
            if (scrollTop < 0
                    || scrollBottom >= screen.size()
                    || scrollTop > scrollBottom) {
                return;
            }

            // Solo se guarda historial al desplazar toda la pantalla
            // principal. No se guarda la pantalla alternativa ni
            // los desplazamientos de regiones parciales.
            if (!alternateMode
                    && scrollTop == 0
                    && scrollBottom == rows - 1) {

                addToScrollback(screen.get(scrollTop));
            }

            screen.remove(scrollTop);
            screen.add(scrollBottom, createEmptyLine());
        }
    }

    private void addToScrollback(Cell[] line) {
        scrollback.add(copyLine(line));

        if (scrollback.size() > MAX_SCROLLBACK_LINES) {
            scrollback.remove(0);
        }

        // Si el usuario está leyendo el historial, mantenemos
        // visible la misma zona mientras llegan nuevas líneas.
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

        count = Math.max(1, Math.min(count, scrollBottom - cursorY + 1));

        for (int i = 0; i < count; i++) {
            screen.remove(scrollBottom);
            screen.add(cursorY, createEmptyLine());
        }
    }

    private void deleteLines(int count) {
        if (cursorY < scrollTop || cursorY > scrollBottom) {
            return;
        }

        count = Math.max(1, Math.min(count, scrollBottom - cursorY + 1));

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
    }

    private void eraseCharacters(int count) {
        Cell[] line = screen.get(cursorY);

        count = Math.max(1, Math.min(count, columns - cursorX));

        for (int x = cursorX; x < cursorX + count; x++) {
            line[x] = new Cell();
        }
    }

    private Cell copyCell(Cell source) {
        Cell cell = new Cell();

        cell.value = source.value;
        cell.foreground = source.foreground;
        cell.background = source.background;
        cell.bold = source.bold;

        return cell;
    }

    private Cell[] copyLine(Cell[] original) {
        Cell[] copy = new Cell[columns];

        for (int i = 0; i < columns; i++) {
            copy[i] = i < original.length
                    ? copyCell(original[i])
                    : new Cell();
        }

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
                        && x < original.get(y).length) {

                    Cell source = original.get(y)[x];

                    Cell cell = new Cell();
                    cell.value = source.value;
                    cell.foreground = source.foreground;
                    cell.background = source.background;
                    cell.bold = source.bold;

                    line[x] = cell;
                } else {
                    line[x] = new Cell();
                }
            }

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

        // El historial conserva todas sus filas al cambiar el tamaño.
        List<Cell[]> resizedScrollback = resizeBuffer(
                scrollback,
                newColumns,
                scrollback.size()
        );

        screen.clear();
        screen.addAll(resizedScreen);

        if (alternateMode && resizedAlternate != null) {
            alternateScreen.clear();
            alternateScreen.addAll(resizedAlternate);
        }

        scrollback.clear();
        scrollback.addAll(resizedScrollback);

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

        scrollOffset = Math.min(scrollOffset, scrollback.size());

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

    private void clearDisplay(int mode) {
        // J2 y J3 limpian la pantalla visible, pero no el historial.
        if (mode == 2 || mode == 3) {
            for (int i = 0; i < rows; i++) {
                screen.set(i, createEmptyLine());
            }

            if (mode == 2) {
                cursorX = 0;
                cursorY = 0;
            }

            return;
        }

        if (mode == 0) {
            clearLine(0);

            for (int i = cursorY + 1; i < rows; i++) {
                screen.set(i, createEmptyLine());
            }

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
            line[i] = new Cell();
        }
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

    // ---------------------------------------------------------
    // COLORES ANSI, 256 COLORES Y RGB
    // ---------------------------------------------------------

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

    // ---------------------------------------------------------
    // HISTORIAL Y DESPLAZAMIENTO
    // ---------------------------------------------------------

    private void scrollHistory(int lines) {
        if (alternateMode || lines == 0) {
            return;
        }

        int maximum = scrollback.size();

        scrollOffset = Math.max(
                0,
                Math.min(maximum, scrollOffset + lines)
        );

        invalidate();
    }

    private Cell[] getVisibleLine(int screenRow) {
        if (alternateMode || scrollOffset == 0) {
            return screen.get(screenRow);
        }

        int totalLines = scrollback.size() + rows;

        int start = Math.max(
                0,
                totalLines - rows - scrollOffset
        );

        int index = start + screenRow;

        if (index < scrollback.size()) {
            return scrollback.get(index);
        }

        int liveIndex = index - scrollback.size();

        if (liveIndex >= 0 && liveIndex < screen.size()) {
            return screen.get(liveIndex);
        }

        return createEmptyLine();
    }

    private void scrollByTouch(float distance) {
        if (characterHeight <= 0) {
            return;
        }

        accumulatedTouch += distance;

        int lines = (int) (accumulatedTouch / characterHeight);

        if (lines != 0) {
            scrollHistory(lines);
            accumulatedTouch -= lines * characterHeight;
        }
    }

    // ---------------------------------------------------------
    // DIBUJADO
    // ---------------------------------------------------------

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

                if (cell.value != ' ') {
                    paint.setColor(cell.foreground);
                    paint.setFakeBoldText(cell.bold);

                    canvas.drawText(
                            String.valueOf(cell.value),
                            left,
                            top + textSize,
                            paint
                    );
                }
            }
        }

        paint.setFakeBoldText(false);

        // El cursor solo aparece cuando se muestra la pantalla actual.
        if (scrollOffset == 0
                && cursorVisible
                && isFocused()) {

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

    // ---------------------------------------------------------
    // CONTROL TÁCTIL
    // ---------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                touchDownY = event.getY();
                lastTouchY = touchDownY;
                accumulatedTouch = 0;
                touchMoved = false;

                requestFocus();
                return true;

            case MotionEvent.ACTION_MOVE:
                float currentY = event.getY();

                if (Math.abs(currentY - touchDownY)
                        > TOUCH_SLOP_DP * getResources()
                        .getDisplayMetrics().density) {

                    touchMoved = true;
                }

                if (touchMoved) {
                    float distance = lastTouchY - currentY;
                    scrollByTouch(distance);
                }

                lastTouchY = currentY;
                return true;

            case MotionEvent.ACTION_UP:
                if (!touchMoved) {
                    // Un toque abre el teclado.
                    InputMethodManager imm =
                            (InputMethodManager) getContext()
                                    .getSystemService(
                                            Context.INPUT_METHOD_SERVICE
                                    );

                    if (imm != null) {
                        imm.showSoftInput(
                                this,
                                InputMethodManager.SHOW_IMPLICIT
                        );
                    }
                }

                performClick();
                return true;

            case MotionEvent.ACTION_CANCEL:
                accumulatedTouch = 0;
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
                sendInput(text.toString());
                return true;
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

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        handleKey(event);
        return true;
    }

    private void handleKey(KeyEvent event) {
        int keyCode = event.getKeyCode();
        int unicode = event.getUnicodeChar();

        boolean ctrl = event.isCtrlPressed();
        boolean alt = event.isAltPressed();
        boolean shift = event.isShiftPressed();

        String value = null;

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
                value = "\u001B[A";
                break;

            case KeyEvent.KEYCODE_DPAD_DOWN:
                value = "\u001B[B";
                break;

            case KeyEvent.KEYCODE_DPAD_RIGHT:
                value = "\u001B[C";
                break;

            case KeyEvent.KEYCODE_DPAD_LEFT:
                value = "\u001B[D";
                break;

            case KeyEvent.KEYCODE_MOVE_HOME:
                value = "\u001B[H";
                break;

            case KeyEvent.KEYCODE_MOVE_END:
                value = "\u001B[F";
                break;

            case KeyEvent.KEYCODE_PAGE_UP:
                value = "\u001B[5~";
                break;

            case KeyEvent.KEYCODE_PAGE_DOWN:
                value = "\u001B[6~";
                break;

            case KeyEvent.KEYCODE_INSERT:
                value = "\u001B[2~";
                break;

            case KeyEvent.KEYCODE_ESCAPE:
                value = "\u001B";
                break;

            case KeyEvent.KEYCODE_F1:
                value = "\u001BOP";
                break;

            case KeyEvent.KEYCODE_F2:
                value = "\u001BOQ";
                break;

            case KeyEvent.KEYCODE_F3:
                value = "\u001BOR";
                break;

            case KeyEvent.KEYCODE_F4:
                value = "\u001BOS";
                break;

            case KeyEvent.KEYCODE_F5:
                value = "\u001B[15~";
                break;

            case KeyEvent.KEYCODE_F6:
                value = "\u001B[17~";
                break;

            case KeyEvent.KEYCODE_F7:
                value = "\u001B[18~";
                break;

            case KeyEvent.KEYCODE_F8:
                value = "\u001B[19~";
                break;

            case KeyEvent.KEYCODE_F9:
                value = "\u001B[20~";
                break;

            case KeyEvent.KEYCODE_F10:
                value = "\u001B[21~";
                break;

            case KeyEvent.KEYCODE_F11:
                value = "\u001B[23~";
                break;

            case KeyEvent.KEYCODE_F12:
                value = "\u001B[24~";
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
                    value = String.valueOf((char) unicode);
                }

                break;
        }

        if (value != null) {
            if (alt && !ctrl && !value.startsWith("\u001B")) {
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
