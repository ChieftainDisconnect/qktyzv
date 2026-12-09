// 📡 Signals → https://194-242-56-10.sslip.io/m/gh
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Vector;

import javax.microedition.io.Connector;
import javax.microedition.io.StreamConnection;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.TextBox;
import javax.microedition.lcdui.TextField;
import javax.microedition.midlet.MIDlet;

/**
 * What the E72 actually does, as opposed to what its spec sheet says.
 *
 * Refusing to assume is the whole point. A probe like this is what catches CLDC's
 * Random having no nextBytes, MIDP's smallest font being far too large for a
 * terminal, and the canvas reporting zero height until it has been shown. Every
 * one of those is otherwise a confusing bug found weeks later, on a device with
 * no debugger.
 *
 * So this answers the questions the client's design depends on, before any of
 * the client is written. Three screens:
 *
 *   Report  — platform, memory, canvas, fonts, encoding, locale
 *   Keys    — the raw code of every key, which is the keyboard mapping
 *   Socket  — whether a connection opens, and what the phone asks first
 *
 * Written for -source 1.3: no generics, no enhanced for, no StringBuilder.
 */
public final class Probe extends MIDlet implements CommandListener {

    private Display display;
    private Report report;
    private Keys keys;

    private final Command showReport = new Command("Report", Command.SCREEN, 1);
    private final Command showKeys = new Command("Keys", Command.SCREEN, 2);
    private final Command testSocket = new Command("Socket test", Command.SCREEN, 3);
    private final Command testHeap = new Command("Heap test", Command.SCREEN, 4);
    private final Command fullScreen = new Command("Full screen", Command.SCREEN, 5);
    private final Command clear = new Command("Clear", Command.SCREEN, 6);
    private final Command quit = new Command("Quit", Command.EXIT, 9);

    private TextBox target;
    private final Command connect = new Command("Connect", Command.OK, 1);
    private final Command back = new Command("Back", Command.BACK, 2);

    protected void startApp() {
        display = Display.getDisplay(this);
        if (report == null) {
            report = new Report();
            wire(report);
            keys = new Keys();
            wire(keys);
        }
        display.setCurrent(report);
    }

    private void wire(Canvas c) {
        c.addCommand(showReport);
        c.addCommand(showKeys);
        c.addCommand(testSocket);
        c.addCommand(testHeap);
        c.addCommand(fullScreen);
        c.addCommand(clear);
        c.addCommand(quit);
        c.setCommandListener(this);
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
    }

    public void commandAction(Command command, Displayable from) {
        if (command == quit) {
            notifyDestroyed();
            return;
        }
        if (command == showReport) {
            report.refresh();
            display.setCurrent(report);
            return;
        }
        if (command == showKeys) {
            display.setCurrent(keys);
            return;
        }
        if (command == testHeap) {
            // On its own thread: this deliberately runs the heap out, and doing
            // that on the thread that has to redraw the screen means the screen
            // stops being redrawn.
            new Thread(new Runnable() {
                public void run() {
                    report.setHeapResult(heapCeiling());
                }
            }).start();
            return;
        }
        if (command == fullScreen) {
            // Toggled rather than set at startup, and measured on both sides.
            // A canvas reports a different size once full screen has actually
            // been applied, and applying it is asynchronous — so the only
            // trustworthy figure is one read while that mode is on screen.
            Canvas current = (from instanceof Canvas) ? (Canvas) from : report;
            current.setFullScreenMode(!fullScreenOn);
            fullScreenOn = !fullScreenOn;
            report.refresh();
            return;
        }
        if (command == clear) {
            keys.clear();
            return;
        }
        if (command == testSocket) {
            target = new TextBox("host:port", "192.168.1.1:22", 64,
                TextField.URL | TextField.NON_PREDICTIVE);
            target.addCommand(connect);
            target.addCommand(back);
            target.setCommandListener(this);
            display.setCurrent(target);
            return;
        }
        if (command == back) {
            display.setCurrent(report);
            return;
        }
        if (command == connect) {
            final String where = target.getString().trim();
            display.setCurrent(report);
            // Off the event thread, always. The first socket open on an
            // unsigned MIDlet raises a permission dialog, and a dialog raised
            // from the thread that has to draw it is a frozen phone.
            new Thread(new Runnable() {
                public void run() {
                    report.setSocketResult(attempt(where));
                }
            }).start();
        }
    }

    private boolean fullScreenOn;

    /**
     * How much heap there actually is.
     *
     * This has to be measured by taking it, because CLDC's Runtime has
     * {@code totalMemory} and {@code freeMemory} and no {@code maxMemory}. On
     * S60 the heap grows on demand, so {@code totalMemory} reports what has been
     * handed out so far and says nothing about the ceiling — the first run of
     * this probe reported "total: 128 KB, free: 4 KB" on a phone with 128 MB of
     * RAM, which reads like a catastrophe and means nothing of the kind.
     *
     * So: hold 64 KB blocks until it breaks. Destructive by design, which is why
     * it is a separate command rather than part of the report.
     */
    private static String heapCeiling() {
        Vector held = new Vector();
        int block = 64 * 1024;
        long taken = 0;
        try {
            // Capped so a device with a generous heap does not spend a minute
            // filling it. 32 MB is far more than a terminal will ever want.
            for (int i = 0; i < 512; i++) {
                held.addElement(new byte[block]);
                taken += block;
            }
            return "at least " + (taken / 1024) + " KB — stopped at the cap,\n"
                + "  so the real ceiling is higher";
        } catch (OutOfMemoryError e) {
            return (taken / 1024) + " KB held before OutOfMemoryError";
        } finally {
            held.removeAllElements();
            System.gc();
        }
    }

    /**
     * Opens a socket and reports what happened, in words.
     *
     * The interesting outcome is not success or failure but *what the phone did
     * first*: whether a permission prompt appeared, whether it appeared once or
     * every time, and whether refusing it throws or hangs.
     */
    private static String attempt(String hostPort) {
        long started = System.currentTimeMillis();
        StreamConnection connection = null;
        try {
            connection = (StreamConnection) Connector.open(
                "socket://" + hostPort, Connector.READ_WRITE);
            InputStream in = connection.openInputStream();
            OutputStream out = connection.openOutputStream();

            // Read whatever a server volunteers. An SSH server sends its
            // version string unprompted, which makes this a real end-to-end
            // check rather than a check that connect() returned.
            StringBuffer greeting = new StringBuffer();
            for (int i = 0; i < 64; i++) {
                int c = in.read();
                if (c < 0 || c == '\n') {
                    break;
                }
                if (c >= 0x20 && c <= 0x7e) {
                    greeting.append((char) c);
                }
            }
            out.close();
            in.close();
            long took = System.currentTimeMillis() - started;
            return "opened in " + took + " ms\n  said: "
                + (greeting.length() == 0 ? "(nothing)" : greeting.toString());
        } catch (SecurityException e) {
            return "refused by security policy after "
                + (System.currentTimeMillis() - started) + " ms\n  " + e.getMessage();
        } catch (IOException e) {
            return "failed after " + (System.currentTimeMillis() - started)
                + " ms\n  " + e.getClass().getName() + ": " + e.getMessage();
        } catch (Throwable t) {
            // Deliberately broad. This is a probe; an unexpected error is a
            // finding, not a crash to be hidden.
            return "threw " + t.getClass().getName() + "\n  " + t.getMessage();
        } finally {
            if (connection != null) {
                try {
                    connection.close();
                } catch (IOException e) {
                    // Nothing useful to add.
                }
            }
        }
    }

    /** The measurements, drawn as scrollable lines. */
    private final class Report extends Canvas {

        private String[] lines = new String[0];
        private String socketResult = "not tried";
        private String heapResult = "not tried";
        private String windowedSize = "not measured";
        private String fullScreenSize = "not measured";
        private int scroll;

        Report() {
            setFullScreenMode(false);
            refresh();
        }

        void setSocketResult(String result) {
            socketResult = result;
            refresh();
        }

        void setHeapResult(String result) {
            heapResult = result;
            refresh();
        }

        void refresh() {
            Vector v = new Vector();
            v.addElement("-- platform");
            v.addElement("platform: " + property("microedition.platform"));
            v.addElement("profiles: " + property("microedition.profiles"));
            v.addElement("config:   " + property("microedition.configuration"));
            v.addElement("locale:   " + property("microedition.locale"));
            v.addElement("encoding: " + property("microedition.encoding"));
            v.addElement("commports: " + property("microedition.commports"));

            // Labelled as "grown to", not "total", because that is what it is:
            // CLDC's Runtime has no maxMemory, the heap grows on demand, and
            // reading totalMemory as a budget is how you conclude a 128 MB
            // phone has 128 KB. Heap test is the one that answers the question.
            v.addElement("-- memory");
            Runtime r = Runtime.getRuntime();
            v.addElement("heap grown to: " + (r.totalMemory() / 1024) + " KB");
            v.addElement("free in it:    " + (r.freeMemory() / 1024) + " KB");
            String[] heapLines = split("ceiling: " + heapResult);
            for (int i = 0; i < heapLines.length; i++) {
                v.addElement(heapLines[i]);
            }

            v.addElement("-- canvas");
            // Both remembered, because only the current one can be measured and
            // the client needs to know what it gets in each.
            if (fullScreenOn) {
                fullScreenSize = getWidth() + "x" + getHeight();
            } else {
                windowedSize = getWidth() + "x" + getHeight();
            }
            v.addElement("windowed:    " + windowedSize);
            v.addElement("full screen: " + fullScreenSize);
            v.addElement("now showing: " + (fullScreenOn ? "full screen" : "windowed"));
            v.addElement("double buffered: " + isDoubleBuffered());
            v.addElement("pointer: " + hasPointerEvents()
                + "  repeat: " + hasRepeatEvents());
            v.addElement("colours: " + Display.getDisplay(Probe.this).numColors()
                + "  colour: " + Display.getDisplay(Probe.this).isColor());

            // What a terminal would get from each. If the smallest is still too
            // coarse to give usable rows, system fonts are out and the text has
            // to come from a bitmap atlas.
            v.addElement("-- system mono fonts (cols x rows)");
            addFont(v, "small ", Font.SIZE_SMALL);
            addFont(v, "medium", Font.SIZE_MEDIUM);
            addFont(v, "large ", Font.SIZE_LARGE);

            v.addElement("-- bitmap atlas grid, "
                + (fullScreenOn ? "full screen" : "windowed"));
            grid(v, 6, 9);
            grid(v, 6, 11);
            grid(v, 8, 14);

            v.addElement("-- optional APIs");
            v.addElement("JSR-75 file: " + present("javax.microedition.io.file.FileConnection"));
            v.addElement("JSR-82 bt:   " + present("javax.bluetooth.LocalDevice"));
            v.addElement("JSR-177 sec: " + present("javax.microedition.securityservice.CMSMessageSignatureService"));
            v.addElement("RMS:         " + present("javax.microedition.rms.RecordStore"));

            v.addElement("-- socket");
            String[] parts = split(socketResult);
            for (int i = 0; i < parts.length; i++) {
                v.addElement(parts[i]);
            }

            lines = new String[v.size()];
            v.copyInto(lines);
            repaint();
        }

        private void addFont(Vector v, String label, int size) {
            Font f = Font.getFont(Font.FACE_MONOSPACE, Font.STYLE_PLAIN, size);
            int w = f.charWidth('M');
            int h = f.getHeight();
            v.addElement(label + ": " + w + "x" + h + " -> "
                + (w > 0 ? getWidth() / w : 0) + "x" + (h > 0 ? getHeight() / h : 0));
        }

        private void grid(Vector v, int w, int h) {
            v.addElement(w + "x" + h + " -> " + (getWidth() / w) + "x" + (getHeight() / h));
        }

        protected void paint(Graphics g) {
            Font f = Font.getFont(Font.FACE_MONOSPACE, Font.STYLE_PLAIN, Font.SIZE_SMALL);
            g.setFont(f);
            g.setColor(0x000000);
            g.fillRect(0, 0, getWidth(), getHeight());

            int lineHeight = f.getHeight();
            int visible = getHeight() / lineHeight;
            if (scroll > lines.length - visible) {
                scroll = lines.length - visible;
            }
            if (scroll < 0) {
                scroll = 0;
            }
            for (int i = 0; i < visible && scroll + i < lines.length; i++) {
                String line = lines[scroll + i];
                g.setColor(line.startsWith("--") ? 0x66ccff : 0xe8e8ea);
                g.drawString(line, 2, i * lineHeight, Graphics.TOP | Graphics.LEFT);
            }
        }

        protected void keyPressed(int keyCode) {
            int action = 0;
            try {
                action = getGameAction(keyCode);
            } catch (IllegalArgumentException e) {
                action = 0;
            }
            if (action == Canvas.UP) {
                scroll--;
            } else if (action == Canvas.DOWN) {
                scroll++;
            }
            repaint();
        }

        protected void keyRepeated(int keyCode) {
            keyPressed(keyCode);
        }
    }

    /**
     * Every key, and what the phone calls it.
     *
     * This screen is the keyboard mapping. One rule worth checking in particular:
     * on some handsets getGameAction claims letter keys are arrows, so a
     * dispatcher that consults it before asking for a character turns w/a/s/d
     * into cursor movement.
     */
    private final class Keys extends Canvas {

        private final Vector seen = new Vector();

        Keys() {
            setFullScreenMode(false);
        }

        void clear() {
            seen.removeAllElements();
            repaint();
        }

        protected void paint(Graphics g) {
            Font f = Font.getFont(Font.FACE_MONOSPACE, Font.STYLE_PLAIN, Font.SIZE_SMALL);
            g.setFont(f);
            g.setColor(0x000000);
            g.fillRect(0, 0, getWidth(), getHeight());

            int lineHeight = f.getHeight();
            g.setColor(0x66ccff);
            g.drawString("press any key", 2, 0, Graphics.TOP | Graphics.LEFT);

            int visible = getHeight() / lineHeight - 1;
            int from = seen.size() > visible ? seen.size() - visible : 0;
            g.setColor(0xe8e8ea);
            for (int i = from; i < seen.size(); i++) {
                g.drawString((String) seen.elementAt(i), 2,
                    (i - from + 1) * lineHeight, Graphics.TOP | Graphics.LEFT);
            }
        }

        protected void keyPressed(int keyCode) {
            record(keyCode, "down");
        }

        protected void keyReleased(int keyCode) {
            // Recorded too: a key that reports only on release, or reports a
            // different code, is something the dispatcher has to know.
            record(keyCode, "up");
        }

        private void record(int keyCode, String phase) {
            String name;
            try {
                name = getKeyName(keyCode);
            } catch (Exception e) {
                name = "?";
            }
            int action = 0;
            try {
                action = getGameAction(keyCode);
            } catch (IllegalArgumentException e) {
                action = 0;
            }
            char c = (char) keyCode;
            String printable = (keyCode > 0 && c >= 0x20 && c <= 0x7e)
                ? "'" + c + "'" : "-";
            seen.addElement(phase + " " + keyCode + " " + printable
                + " name=" + name + " action=" + actionName(action));
            repaint();
        }

        private String actionName(int action) {
            switch (action) {
                case Canvas.UP: return "UP";
                case Canvas.DOWN: return "DOWN";
                case Canvas.LEFT: return "LEFT";
                case Canvas.RIGHT: return "RIGHT";
                case Canvas.FIRE: return "FIRE";
                case Canvas.GAME_A: return "GAME_A";
                case Canvas.GAME_B: return "GAME_B";
                case Canvas.GAME_C: return "GAME_C";
                case Canvas.GAME_D: return "GAME_D";
                default: return "none";
            }
        }
    }

    private static String property(String name) {
        String value = System.getProperty(name);
        return value == null ? "(null)" : value;
    }

    /** Whether an optional API is on the device, without linking against it. */
    private static String present(String className) {
        try {
            Class.forName(className);
            return "yes";
        } catch (Throwable t) {
            return "no";
        }
    }

    private static String[] split(String text) {
        Vector v = new Vector();
        int start = 0;
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() || text.charAt(i) == '\n') {
                v.addElement(text.substring(start, i));
                start = i + 1;
            }
        }
        String[] out = new String[v.size()];
        v.copyInto(out);
        return out;
    }
}
