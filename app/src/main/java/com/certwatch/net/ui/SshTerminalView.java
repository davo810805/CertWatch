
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

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backgroundPaint = new Paint();
    private final Rect textBounds = new Rect();

    private final List<Cell[]> screen = new ArrayList<>();
    private final List<Cell[]> alternateScreen = new ArrayList<>();

    private OnTerminalInputListener inputListener;
    private OnTerminalSizeChangedListener sizeChangedListener;

    private int columns = 80;
    private int rows = 24;

    private int cursorX;
    private int cursorY;

    private int savedCursorX;
    private int savedCursorY;

    private int foreground = Color.rgb(220, 220, 220);
    private int background = Color.BLACK;

    private boolean bold;
    private boolean cursorVisible = true;
    private boolean alternateMode;

    private float characterWidth;
    private float characterHeight;
    private float textSize = 16f;

    private final StringBuilder escapeBuffer = new StringBuilder();

    private boolean escapeMode;
    private boolean csiMode;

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

        foreground = Color.rgb(220, 220, 220);
        background = Color.BLACK;

        bold = false;

        escapeMode = false;
        csiMode = false;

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
                escapeBuffer.setLength(0);
                return;

            case '\r':
                cursorX = 0;
                return;

            case '\n':
                cursorY++;

                if (cursorY >= rows) {
                    scrollScreen();
                    cursorY = rows - 1;
                }

                return;

            case '\b':
                if (cursorX > 0) {
                    cursorX--;
                }
                return;

            case '\t':
                cursorX = Math.min(
                        columns - 1,
                        ((cursorX / 8) + 1) * 8
                );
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
            cursorY++;

            if (cursorY >= rows) {
                scrollScreen();
                cursorY = rows - 1;
            }
        }

        Cell cell = screen.get(cursorY)[cursorX];

        cell.value = c;
        cell.foreground = foreground;
        cell.background = background;
        cell.bold = bold;

        cursorX++;
    }

    private void processEscape(char c) {

        if (!csiMode && escapeBuffer.length() == 0) {

            if (c == '[') {
                csiMode = true;
                return;
            }

            if (c == '7') {
                savedCursorX = cursorX;
                savedCursorY = cursorY;
                escapeMode = false;
                return;
            }

            if (c == '8') {
                cursorX = savedCursorX;
                cursorY = savedCursorY;
                clampCursor();
                escapeMode = false;
                return;
            }

            if (c == 'D') {

                cursorY++;

                if (cursorY >= rows) {
                    scrollScreen();
                    cursorY = rows - 1;
                }

                escapeMode = false;
                return;
            }

            if (c == 'M') {
                cursorY = Math.max(0, cursorY - 1);
                escapeMode = false;
                return;
            }

            escapeMode = false;
            return;
        }

        escapeBuffer.append(c);

        if (c >= '@' && c <= '~') {

            executeCsi(escapeBuffer.toString());

            escapeBuffer.setLength(0);
            escapeMode = false;
            csiMode = false;
        }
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
                : parameters.split(";");

        int first = getParameter(values, 0, 1);

        switch (command) {

            case 'A':
                cursorY = Math.max(0, cursorY - first);
                break;

            case 'B':
                cursorY = Math.min(rows - 1, cursorY + first);
                break;

            case 'C':
                cursorX = Math.min(columns - 1, cursorX + first);
                break;

            case 'D':
                cursorX = Math.max(0, cursorX - first);
                break;

            case 'H':
            case 'f':

                cursorY = Math.max(
                        0,
                        Math.min(rows - 1,
                                getParameter(values, 0, 1) - 1)
                );

                cursorX = Math.max(
                        0,
                        Math.min(columns - 1,
                                getParameter(values, 1, 1) - 1)
                );

                break;

            case 'J':
                clearDisplay(getParameter(values, 0, 0));
                break;

            case 'K':
                clearLine(getParameter(values, 0, 0));
                break;

            case 'm':
                applyColors(values);
                break;

            case 's':
                savedCursorX = cursorX;
                savedCursorY = cursorY;
                break;

            case 'u':
                cursorX = savedCursorX;
                cursorY = savedCursorY;
                clampCursor();
                break;

            case 'h':
            case 'l':

                if (privateMode) {
                    handlePrivateMode(
                            values,
                            command == 'h'
                    );
                }

                break;

            case 'G':
                cursorX = Math.max(
                        0,
                        Math.min(columns - 1, first - 1)
                );
                break;

            case 'd':
                cursorY = Math.max(
                        0,
                        Math.min(rows - 1, first - 1)
                );
                break;

            case 'r':
                cursorY = 0;
                cursorX = 0;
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
            return Integer.parseInt(values[index]);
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

                if (mode == 25) {
                    cursorVisible = enabled;
                }

                if (mode == 1049) {
                    switchAlternateScreen(enabled);
                }

            } catch (NumberFormatException ignored) {
            }
        }
    }

    private void switchAlternateScreen(boolean enabled) {

        if (enabled && !alternateMode) {

            alternateScreen.clear();

            for (Cell[] line : screen) {
                alternateScreen.add(copyLine(line));
            }

            alternateMode = true;
            resetScreen();

        } else if (!enabled && alternateMode) {

            screen.clear();

            for (Cell[] line : alternateScreen) {
                screen.add(copyLine(line));
            }

            alternateScreen.clear();

            alternateMode = false;

            cursorX = 0;
            cursorY = 0;
        }
    }

    private Cell[] copyLine(Cell[] original) {

        Cell[] copy = new Cell[columns];

        for (int i = 0; i < columns; i++) {

            Cell source = original[i];
            Cell cell = new Cell();

            cell.value = source.value;
            cell.foreground = source.foreground;
            cell.background = source.background;
            cell.bold = source.bold;

            copy[i] = cell;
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

        // Guardar el contenido antes de modificar la pantalla.
        List<Cell[]> oldScreen = screenCopy();

        List<Cell[]> resizedScreen =
                resizeBuffer(oldScreen, newColumns, newRows);

        List<Cell[]> resizedAlternate = null;

        if (alternateMode) {
            resizedAlternate = resizeBuffer(
                    alternateScreen,
                    newColumns,
                    newRows
            );
        }

        // Aplicar las nuevas dimensiones.
        screen.clear();
        screen.addAll(resizedScreen);

        if (alternateMode && resizedAlternate != null) {
            alternateScreen.clear();
            alternateScreen.addAll(resizedAlternate);
        }

        columns = newColumns;
        rows = newRows;

        cursorX = Math.min(cursorX, columns - 1);
        cursorY = Math.min(cursorY, rows - 1);

        savedCursorX = Math.min(savedCursorX, columns - 1);
        savedCursorY = Math.min(savedCursorY, rows - 1);

        invalidate();

        if (sizeChangedListener != null) {
            sizeChangedListener.onTerminalSizeChanged(
                    columns,
                    rows
            );
        }
    }

    private List<Cell[]> screenCopy() {

        List<Cell[]> copy = new ArrayList<>();

        for (Cell[] line : screen) {
            copy.add(copyLine(line));
        }

        return copy;
    }

    private void clampCursor() {

        cursorX = Math.max(0, Math.min(columns - 1, cursorX));
        cursorY = Math.max(0, Math.min(rows - 1, cursorY));
    }

    private void clearDisplay(int mode) {

        if (mode == 2 || mode == 3) {

            for (int i = 0; i < rows; i++) {
                screen.set(i, createEmptyLine());
            }

            cursorX = 0;
            cursorY = 0;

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
        }

        for (int i = start; i <= end; i++) {
            line[i] = new Cell();
        }
    }

    private void applyColors(String[] values) {

        if (values.length == 0) {
            resetColors();
            return;
        }

        for (String value : values) {

            int code;

            try {
                code = value.isEmpty()
                        ? 0
                        : Integer.parseInt(value);
            } catch (NumberFormatException e) {
                continue;
            }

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
            }
        }
    }

    private void resetColors() {

        foreground = Color.rgb(220, 220, 220);
        background = Color.BLACK;
        bold = false;
    }

    private void scrollScreen() {

        if (screen.isEmpty()) {
            return;
        }

        screen.remove(0);
        screen.add(createEmptyLine());
    }

    @Override
    protected void onDraw(Canvas canvas) {

        super.onDraw(canvas);

        canvas.drawColor(Color.BLACK);

        if (characterWidth <= 0 || characterHeight <= 0) {
            return;
        }

        for (int y = 0; y < rows; y++) {

            Cell[] line = screen.get(y);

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

        if (cursorVisible && isFocused()) {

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

    @Override
    public boolean onTouchEvent(MotionEvent event) {

        if (event.getAction() == MotionEvent.ACTION_DOWN) {

            requestFocus();

            InputMethodManager imm =
                    (InputMethodManager) getContext()
                            .getSystemService(Context.INPUT_METHOD_SERVICE);

            if (imm != null) {
                imm.showSoftInput(
                        this,
                        InputMethodManager.SHOW_IMPLICIT
                );
            }

            return true;
        }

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

        String value = null;

        switch (event.getKeyCode()) {

            case KeyEvent.KEYCODE_ENTER:
                value = "\r";
                break;

            case KeyEvent.KEYCODE_DEL:
                value = "\u007F";
                break;

            case KeyEvent.KEYCODE_TAB:
                value = "\t";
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

            case KeyEvent.KEYCODE_ESCAPE:
                value = "\u001B";
                break;

            default:

                if (event.isCtrlPressed()) {

                    int unicode = event.getUnicodeChar();

                    if (unicode >= 'a' && unicode <= 'z') {
                        value = String.valueOf(
                                (char) (unicode - 'a' + 1)
                        );
                    }
                }

                break;
        }

        if (value != null) {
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
