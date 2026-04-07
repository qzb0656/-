import java.awt.AWTException;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.KeyEvent;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

public class KeyboardTyperApp extends JFrame {
    private static final int START_DELAY_SECONDS = 3;
    private static final int KEY_STROKE_DELAY_MS = 12;
    private static final int AFTER_ENTER_DELAY_MS = 30;
    private static final int SELECTION_DELAY_MS = 20;

    private final JTextArea contentArea = new JTextArea(18, 72);
    private final JCheckBox codeModeCheckBox =
            new JCheckBox("代码模式：换行后先清掉网站自动补的缩进，再按原样输入下一行");
    private final JSpinner intervalSpinner =
            new JSpinner(new SpinnerNumberModel(20, 0, 1000, 5));
    private final JButton startButton = new JButton("启动（3 秒后开始）");
    private final JButton stopButton = new JButton("停止");
    private final JLabel statusLabel = new JLabel("状态：等待输入");

    private final Robot robot;
    private volatile boolean stopRequested;
    private volatile boolean running;

    public KeyboardTyperApp() throws AWTException {
        super("键盘模拟输入小工具");
        this.robot = new Robot();
        this.robot.setAutoWaitForIdle(false);
        initUi();
        bindActions();
    }

    private void initUi() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(12, 12));

        JPanel rootPanel = new JPanel(new BorderLayout(12, 12));
        rootPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel topPanel = new JPanel();
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));

        JLabel titleLabel = new JLabel("把内容粘贴到下方，点击启动后会在 3 秒后开始模拟键盘输入。");
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 15f));

        JLabel tipLabel = new JLabel(
                "<html>使用步骤：1. 粘贴内容  2. 点启动  3. 在 3 秒内把光标切到目标网站输入框。<br>"
                        + "如果目标网站回车后会自动缩进，请勾选代码模式。</html>");
        tipLabel.setForeground(new Color(70, 70, 70));

        topPanel.add(titleLabel);
        topPanel.add(new JLabel(" "));
        topPanel.add(tipLabel);

        contentArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        contentArea.setLineWrap(false);
        contentArea.setTabSize(4);
        JScrollPane scrollPane = new JScrollPane(contentArea);
        scrollPane.setPreferredSize(new Dimension(840, 420));

        JPanel controlsPanel = new JPanel(new GridLayout(0, 1, 8, 8));

        JPanel optionsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        optionsRow.add(codeModeCheckBox);
        optionsRow.add(new JLabel("字符间隔(ms)："));
        optionsRow.add(intervalSpinner);

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        buttonRow.add(startButton);
        stopButton.setBackground(new Color(200, 60, 60));
        stopButton.setForeground(Color.WHITE);
        stopButton.setFocusPainted(false);
        stopButton.setToolTipText("输入过程中点击这里可以停止");
        buttonRow.add(stopButton);
        stopButton.setEnabled(false);

        controlsPanel.add(optionsRow);
        controlsPanel.add(buttonRow);
        controlsPanel.add(statusLabel);

        rootPanel.add(topPanel, BorderLayout.NORTH);
        rootPanel.add(scrollPane, BorderLayout.CENTER);
        rootPanel.add(controlsPanel, BorderLayout.SOUTH);

        add(rootPanel, BorderLayout.CENTER);
        pack();
        setLocationRelativeTo(null);
    }

    private void bindActions() {
        startButton.addActionListener(event -> startTyping());
        stopButton.addActionListener(event -> requestStop());
    }

    private void startTyping() {
        if (running) {
            return;
        }

        String text = contentArea.getText();
        if (text.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先粘贴要输入的内容。", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        final boolean codeMode = codeModeCheckBox.isSelected();
        final int intervalMs = (Integer) intervalSpinner.getValue();

        stopRequested = false;
        running = true;
        startButton.setEnabled(false);
        stopButton.setEnabled(true);

        Thread worker = new Thread(() -> runTypingTask(text, codeMode, intervalMs), "keyboard-typer-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private void runTypingTask(String text, boolean codeMode, int intervalMs) {
        Transferable originalClipboard = null;
        boolean clipboardUsed = false;
        try {
            updateStatus("状态：请在 3 秒内切到目标输入框");
            for (int remaining = START_DELAY_SECONDS; remaining > 0; remaining--) {
                if (stopRequested) {
                    updateStatus("状态：已取消");
                    return;
                }
                updateStatus("状态：" + remaining + " 秒后开始，请切到目标输入框");
                Thread.sleep(1000L);
            }

            if (containsNonAscii(text)) {
                originalClipboard = safeGetClipboardContents();
                updateStatus("状态：检测到非 ASCII 字符，将对少数字符使用剪贴板兜底输入");
            } else {
                updateStatus("状态：开始输入...");
            }

            String normalizedText = normalizeLineEndings(text);
            String[] lines = normalizedText.split("\n", -1);

            for (int i = 0; i < lines.length; i++) {
                if (stopRequested) {
                    updateStatus("状态：已停止");
                    return;
                }

                if (i > 0) {
                    pressKey(KeyEvent.VK_ENTER);
                    Thread.sleep(AFTER_ENTER_DELAY_MS);
                    if (codeMode) {
                        clearAutoIndentOnNewLine();
                    }
                }

                clipboardUsed |= typeLine(lines[i], intervalMs);
                updateStatus("状态：输入中 " + i + "/" + (lines.length - 1) + " 行");
            }

            updateStatus("状态：输入完成");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            updateStatus("状态：任务被中断");
        } catch (Exception ex) {
            String message = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            updateStatus("状态：失败 - " + message);
            showError(message);
        } finally {
            if (clipboardUsed) {
                restoreClipboard(originalClipboard);
            }
            SwingUtilities.invokeLater(() -> {
                running = false;
                stopRequested = false;
                startButton.setEnabled(true);
                stopButton.setEnabled(false);
            });
        }
    }

    private boolean typeLine(String line, int intervalMs) throws InterruptedException {
        boolean clipboardUsed = false;
        for (int i = 0; i < line.length(); i++) {
            if (stopRequested) {
                return clipboardUsed;
            }

            char current = line.charAt(i);
            if (isDirectlyTypable(current)) {
                typeSupportedCharacter(current);
            } else {
                pasteSingleCharacter(current);
                clipboardUsed = true;
            }

            if (intervalMs > 0) {
                Thread.sleep(intervalMs);
            }
        }
        return clipboardUsed;
    }

    private void clearAutoIndentOnNewLine() throws InterruptedException {
        robot.keyPress(KeyEvent.VK_SHIFT);
        Thread.sleep(KEY_STROKE_DELAY_MS);
        robot.keyPress(KeyEvent.VK_HOME);
        Thread.sleep(SELECTION_DELAY_MS);
        robot.keyRelease(KeyEvent.VK_HOME);
        Thread.sleep(KEY_STROKE_DELAY_MS);
        robot.keyRelease(KeyEvent.VK_SHIFT);
        Thread.sleep(KEY_STROKE_DELAY_MS);

        pressKey(KeyEvent.VK_DELETE);
    }

    private boolean isDirectlyTypable(char ch) {
        return ch == '\t' || (ch >= 32 && ch <= 126);
    }

    private void typeSupportedCharacter(char ch) throws InterruptedException {
        if (ch >= 'a' && ch <= 'z') {
            pressKey(KeyEvent.VK_A + (ch - 'a'));
            return;
        }
        if (ch >= 'A' && ch <= 'Z') {
            pressShiftedKey(KeyEvent.VK_A + (ch - 'A'));
            return;
        }
        if (ch >= '0' && ch <= '9') {
            pressKey(KeyEvent.VK_0 + (ch - '0'));
            return;
        }

        switch (ch) {
            case ' ' -> pressKey(KeyEvent.VK_SPACE);
            case '\t' -> pressKey(KeyEvent.VK_TAB);
            case '-' -> pressKey(KeyEvent.VK_MINUS);
            case '_' -> pressShiftedKey(KeyEvent.VK_MINUS);
            case '=' -> pressKey(KeyEvent.VK_EQUALS);
            case '+' -> pressShiftedKey(KeyEvent.VK_EQUALS);
            case '[' -> pressKey(KeyEvent.VK_OPEN_BRACKET);
            case '{' -> pressShiftedKey(KeyEvent.VK_OPEN_BRACKET);
            case ']' -> pressKey(KeyEvent.VK_CLOSE_BRACKET);
            case '}' -> pressShiftedKey(KeyEvent.VK_CLOSE_BRACKET);
            case '\\' -> pressKey(KeyEvent.VK_BACK_SLASH);
            case '|' -> pressShiftedKey(KeyEvent.VK_BACK_SLASH);
            case ';' -> pressKey(KeyEvent.VK_SEMICOLON);
            case ':' -> pressShiftedKey(KeyEvent.VK_SEMICOLON);
            case '\'' -> pressKey(KeyEvent.VK_QUOTE);
            case '"' -> pressShiftedKey(KeyEvent.VK_QUOTE);
            case ',' -> pressKey(KeyEvent.VK_COMMA);
            case '<' -> pressShiftedKey(KeyEvent.VK_COMMA);
            case '.' -> pressKey(KeyEvent.VK_PERIOD);
            case '>' -> pressShiftedKey(KeyEvent.VK_PERIOD);
            case '/' -> pressKey(KeyEvent.VK_SLASH);
            case '?' -> pressShiftedKey(KeyEvent.VK_SLASH);
            case '`' -> pressKey(KeyEvent.VK_BACK_QUOTE);
            case '~' -> pressShiftedKey(KeyEvent.VK_BACK_QUOTE);
            case '!' -> pressShiftedKey(KeyEvent.VK_1);
            case '@' -> pressShiftedKey(KeyEvent.VK_2);
            case '#' -> pressShiftedKey(KeyEvent.VK_3);
            case '$' -> pressShiftedKey(KeyEvent.VK_4);
            case '%' -> pressShiftedKey(KeyEvent.VK_5);
            case '^' -> pressShiftedKey(KeyEvent.VK_6);
            case '&' -> pressShiftedKey(KeyEvent.VK_7);
            case '*' -> pressShiftedKey(KeyEvent.VK_8);
            case '(' -> pressShiftedKey(KeyEvent.VK_9);
            case ')' -> pressShiftedKey(KeyEvent.VK_0);
            default -> throw new IllegalArgumentException("不支持的字符：" + ch);
        }
    }

    private void pasteSingleCharacter(char ch) throws InterruptedException {
        Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
        clipboard.setContents(new StringSelection(String.valueOf(ch)), null);
        robot.keyPress(KeyEvent.VK_CONTROL);
        Thread.sleep(KEY_STROKE_DELAY_MS);
        robot.keyPress(KeyEvent.VK_V);
        Thread.sleep(KEY_STROKE_DELAY_MS);
        robot.keyRelease(KeyEvent.VK_V);
        Thread.sleep(KEY_STROKE_DELAY_MS);
        robot.keyRelease(KeyEvent.VK_CONTROL);
        Thread.sleep(KEY_STROKE_DELAY_MS);
    }

    private void pressKey(int keyCode) throws InterruptedException {
        robot.keyPress(keyCode);
        Thread.sleep(KEY_STROKE_DELAY_MS);
        robot.keyRelease(keyCode);
        Thread.sleep(KEY_STROKE_DELAY_MS);
    }

    private void pressShiftedKey(int keyCode) throws InterruptedException {
        robot.keyPress(KeyEvent.VK_SHIFT);
        Thread.sleep(KEY_STROKE_DELAY_MS);
        robot.keyPress(keyCode);
        Thread.sleep(KEY_STROKE_DELAY_MS);
        robot.keyRelease(keyCode);
        Thread.sleep(KEY_STROKE_DELAY_MS);
        robot.keyRelease(KeyEvent.VK_SHIFT);
        Thread.sleep(KEY_STROKE_DELAY_MS);
    }

    private void requestStop() {
        if (!running) {
            return;
        }
        stopRequested = true;
        updateStatus("状态：正在停止...");
    }

    private void updateStatus(String status) {
        SwingUtilities.invokeLater(() -> statusLabel.setText(status));
    }

    private void showError(String message) {
        SwingUtilities.invokeLater(() ->
                JOptionPane.showMessageDialog(this, message, "错误", JOptionPane.ERROR_MESSAGE));
    }

    private String normalizeLineEndings(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private boolean containsNonAscii(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (!isDirectlyTypable(text.charAt(i)) && text.charAt(i) != '\n' && text.charAt(i) != '\r') {
                return true;
            }
        }
        return false;
    }

    private Transferable safeGetClipboardContents() {
        try {
            return Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
        } catch (IllegalStateException ex) {
            return null;
        }
    }

    private void restoreClipboard(Transferable originalClipboard) {
        if (originalClipboard == null) {
            return;
        }
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(originalClipboard, null);
        } catch (IllegalStateException ignored) {
            // 如果系统剪贴板正忙，就保持当前内容即可，不影响主功能。
        }
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // 保持默认外观即可。
        }

        SwingUtilities.invokeLater(() -> {
            try {
                KeyboardTyperApp app = new KeyboardTyperApp();
                app.setVisible(true);
            } catch (AWTException ex) {
                JOptionPane.showMessageDialog(
                        null,
                        "无法初始化键盘模拟功能：" + ex.getMessage(),
                        "启动失败",
                        JOptionPane.ERROR_MESSAGE);
            }
        });
    }
}
