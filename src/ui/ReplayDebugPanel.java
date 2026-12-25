import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Locale;
import java.util.function.LongConsumer;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * The debug track of a replay (ReplayTrace): the messages in the order they were sent with the path each went along,
 * and CPU and memory over the take. Both follow the replay position; choosing a message or a time moves it there.
 */
final class ReplayDebugPanel extends JPanel {
    private final ReplayTrace trace;
    private final long duration;
    private final LongConsumer seek;
    private final MessageModel model=new MessageModel();
    private final JTable table=new JTable(model);
    private final JTextArea detail=new JTextArea(6,40);
    private final JTextField filter=new JTextField(14);
    private final JCheckBox hideNoisy=new JCheckBox(t("Hide idle and mouseWithin"),true);
    private final JCheckBox handledOnly=new JCheckBox(t("Only messages a handler took"),false);
    /** Only the changes of state (STATE-MACHINE-SPEC-ja.md §8): the enterState messages, "new,old" to their object */
    private final JCheckBox statesOnly=new JCheckBox(t("Only state changes"),false);
    private final JCheckBox follow=new JCheckBox(t("Follow replay"),true);
    private final JLabel summary=new JLabel();
    private final Graph graph=new Graph();
    private long currentUs;
    private boolean internal;

    ReplayDebugPanel(ReplayTrace trace,long duration,LongConsumer seek) {
        super(new BorderLayout());
        this.trace=trace;
        this.duration=duration;
        this.seek=seek;
        setName("replayDebug");

        table.setName("replayMessages");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        table.setFillsViewportHeight(true);
        int[] widths={78,170,150,96};
        for (int i=0;i<widths.length;i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        table.getColumnModel().getColumn(4).setPreferredWidth(420);
        table.setDefaultRenderer(Object.class,new Renderer());
        table.getSelectionModel().addListSelectionListener(e->{
            if (e.getValueIsAdjusting()) return;
            int row=table.getSelectedRow();
            showDetail(row);
            if (!internal && row>=0) {
                follow.setSelected(false);
                seek.accept(trace.messages.get(model.rows.get(row)).us);
            }
        });
        detail.setEditable(false);
        detail.setLineWrap(false);
        detail.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        detail.setName("replayMessageDetail");

        filter.setName("replayMessageFilter");
        filter.setToolTipText(t("Show messages whose name, target or path contains this text"));
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refilter(); }
            @Override public void removeUpdate(DocumentEvent e) { refilter(); }
            @Override public void changedUpdate(DocumentEvent e) { refilter(); }
        });
        hideNoisy.setName("replayHideNoisy");
        handledOnly.setName("replayHandledOnly");
        statesOnly.setName("replayStatesOnly");
        statesOnly.setToolTipText(t("Only the enterState messages: the new state, the one before, and the object"));
        statesOnly.addActionListener(e->refilter());
        follow.setName("replayFollow");
        hideNoisy.addActionListener(e->refilter());
        handledOnly.addActionListener(e->refilter());
        follow.addActionListener(e->{ if (follow.isSelected()) setTime(currentUs); });
        JButton export=new JButton(t("Export Debug Log…"));
        export.setName("replayExportLog");
        export.addActionListener(e->exportLog());

        JPanel tools=new JPanel(new FlowLayout(FlowLayout.LEADING,6,2));
        tools.add(new JLabel(t("Find")));
        tools.add(filter);
        tools.add(hideNoisy);
        tools.add(handledOnly);
        tools.add(statesOnly);
        tools.add(follow);
        tools.add(export);
        JPanel messages=new JPanel(new BorderLayout());
        messages.add(tools,BorderLayout.NORTH);
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(table),new JScrollPane(detail));
        split.setResizeWeight(0.7);
        split.setBorder(null);
        messages.add(split,BorderLayout.CENTER);
        messages.add(summary,BorderLayout.SOUTH);

        JTabbedPane tabs=new JTabbedPane();
        tabs.setName("replayDebugTabs");
        tabs.addTab(t("Messages"),messages);
        tabs.addTab(t("CPU and Memory"),graph);
        tabs.addTab(t("Script Errors ({0})",trace.errors.size()),errorsPanel());
        add(tabs,BorderLayout.CENTER);
        refilter();
    }

    /** The replay is at us now */
    void setTime(long us) {
        currentUs=us;
        graph.repaint();
        if (!follow.isSelected()) return;
        int row=rowAt(us);
        internal=true;
        try {
            if (row<0) table.clearSelection();
            else if (table.getSelectedRow()!=row) {
                table.setRowSelectionInterval(row,row);
                table.scrollRectToVisible(table.getCellRect(row,0,true));
            }
        } finally { internal=false; }
    }

    /** The last shown message sent at or before us */
    private int rowAt(long us) {
        int low=0,high=model.rows.size();
        while (low<high) {
            int mid=(low+high)>>>1;
            if (trace.messages.get(model.rows.get(mid)).us<=us) low=mid+1;
            else high=mid;
        }
        return low-1;
    }

    private void refilter() {
        String find=filter.getText().trim().toLowerCase(Locale.ROOT);
        var rows=new ArrayList<Integer>();
        for (int i=0;i<trace.messages.size();i++) {
            var m=trace.messages.get(i);
            String name=trace.string(m.name);
            if (hideNoisy.isSelected() && ReplayTrace.NOISY.contains(name.toLowerCase(Locale.ROOT))) continue;
            if (handledOnly.isSelected() && !m.handled()) continue;
            if (statesOnly.isSelected() && !name.equalsIgnoreCase("enterState")) continue;
            if (!find.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(find)
                    && !trace.string(m.target).toLowerCase(Locale.ROOT).contains(find)
                    && !trace.path(m).toLowerCase(Locale.ROOT).contains(find)
                    && (m.params==null || !m.params.toLowerCase(Locale.ROOT).contains(find))) continue;
            rows.add(i);
        }
        model.rows=rows;
        model.fireTableDataChanged();
        summary.setText(" "+t("{0} of {1} messages shown",rows.size(),trace.messages.size())
            +(trace.dropped>0?"  · "+t("{0} more not recorded (limit reached)",trace.dropped):"")
            +(trace.quiet>0?"  · "+t("{0} idle/mouseWithin without a handler left out",trace.quiet):""));
        setTime(currentUs);
    }

    private void showDetail(int row) {
        if (row<0) { detail.setText(""); return; }
        int index=model.rows.get(row);
        var m=trace.messages.get(index);
        StringBuilder text=new StringBuilder();
        text.append(ReplayWindow.time(m.us)).append("  ").append(m.function?t("function"):t("message")).append(' ')
            .append(trace.string(m.name));
        if (m.params!=null && !m.params.isEmpty()) text.append(' ').append(m.params);
        text.append('\n').append(t("Target: {0}",trace.string(m.target))).append('\n');
        if (m.parent>=0) {
            var p=trace.messages.get(m.parent);
            text.append(t("Sent from the handler of {0} ({1})",trace.string(p.name),ReplayWindow.time(p.us))).append('\n');
        } else text.append(t("Sent by HyperCard (an event, a menu item or the message box)")).append('\n');
        text.append(t("Took {0} ms",ReplayTrace.ms(m.durUs))).append('\n').append(t("Path:")).append('\n');
        int n=1;
        for (var s:m.steps) {
            text.append(String.format(Locale.ROOT,"  %d. ",n++)).append(trace.string(s.object()));
            if (s.handler()) text.append("   ").append(t("handler {0}",ReplayTrace.outcome(s))).append(", ")
                .append(ReplayTrace.ms(s.durUs())).append(" ms");
            else text.append("   ").append(t("no handler"));
            text.append('\n');
        }
        if (!m.taken()) text.append(String.format(Locale.ROOT,"  %d. ",n)).append("HyperCard\n");
        for (var e:trace.errors) if (e.message()==index) text.append(t("Error: {0}",e.text())).append("  (")
            .append(trace.string(e.object())).append(", ").append(t("line {0}",e.line()+1)).append(")\n");
        detail.setText(text.toString());
        detail.setCaretPosition(0);
    }

    private JComponent errorsPanel() {
        var list=new DefaultListModel<String>();
        for (var e:trace.errors) list.addElement(ReplayWindow.time(e.us())+"  "+e.text()+"  — "+trace.string(e.object())
            +", "+t("line {0}",e.line()+1)+(e.statement().isEmpty()?"":": "+e.statement()));
        JList<String> errors=new JList<>(list);
        errors.setName("replayErrors");
        errors.addListSelectionListener(e->{
            if (e.getValueIsAdjusting() || errors.getSelectedIndex()<0) return;
            follow.setSelected(false);
            seek.accept(trace.errors.get(errors.getSelectedIndex()).us());
        });
        return new JScrollPane(errors);
    }

    private void exportLog() {
        JFileChooser chooser=new JFileChooser(javax.swing.filechooser.FileSystemView.getFileSystemView().getDefaultDirectory());
        chooser.setDialogTitle(t("Export Debug Log…"));
        chooser.setSelectedFile(new java.io.File(chooser.getCurrentDirectory(),"Recording-debug.txt"));
        if (PCARD.showFileChooser(chooser,this,true,false)!=JFileChooser.APPROVE_OPTION) return;
        Path target=chooser.getSelectedFile().toPath().toAbsolutePath();
        if (!target.getFileName().toString().contains(".")) target=target.resolveSibling(target.getFileName()+".txt");
        if (Files.exists(target) && JOptionPane.showConfirmDialog(this,t("Replace the existing file {0}?",target.getFileName()),
                t("Export Debug Log…"),JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE)!=JOptionPane.YES_OPTION) return;
        try (var writer=Files.newBufferedWriter(target,StandardCharsets.UTF_8)) {
            trace.writeText(writer);
            JOptionPane.showMessageDialog(this,t("Debug log saved to {0}",target));
        } catch (IOException ex) { ReplayWindow.error(this,ex); }
    }

    private final class MessageModel extends AbstractTableModel {
        ArrayList<Integer> rows=new ArrayList<>();
        private final String[] names={t("Time"),t("Message"),t("Target"),t("Duration (ms)"),t("Path")};
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return names.length; }
        @Override public String getColumnName(int column) { return names[column]; }
        @Override public Object getValueAt(int row,int column) {
            var m=trace.messages.get(rows.get(row));
            return switch (column) {
                case 0 -> ReplayWindow.time(m.us);
                case 1 -> "  ".repeat(Math.min(m.depth,12))+trace.string(m.name)+(m.function?"()":"")
                    +(m.params==null || m.params.isEmpty()?"":" "+m.params);
                case 2 -> trace.string(m.target);
                case 3 -> ReplayTrace.ms(m.durUs);
                default -> trace.path(m);
            };
        }
    }

    /** Errors red, messages that ran no handler grey */
    private final class Renderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t,Object value,boolean selected,boolean focus,int row,int column) {
            super.getTableCellRendererComponent(t,value,selected,focus,row,column);
            setHorizontalAlignment(column==3?RIGHT:LEFT);
            if (!selected) {
                var m=trace.messages.get(model.rows.get(row));
                setForeground(m.failed()?new Color(0xC0,0x20,0x20):m.handled()?t.getForeground():Color.GRAY);
            }
            return this;
        }
    }

    /** CPU (whole program, script thread, event thread) above, heap below; the replay position as a line */
    private final class Graph extends JComponent {
        private static final Color CPU=new Color(0x2F6FD0), SCRIPT=new Color(0xD0782F), UI=new Color(0x3A9A4A),
            USED=new Color(0x7A4FC0), COMMITTED=new Color(0xA0A0A0), ERROR=new Color(0xD02020);
        private int hoverX=-1;

        Graph() {
            setName("replayGraph");
            setPreferredSize(new Dimension(600,220));
            var mouse=new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { seekTo(e.getX()); }
                @Override public void mouseDragged(MouseEvent e) { seekTo(e.getX()); hover(e.getX()); }
                @Override public void mouseMoved(MouseEvent e) { hover(e.getX()); }
                @Override public void mouseExited(MouseEvent e) { hoverX=-1; repaint(); }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            ToolTipManager.sharedInstance().registerComponent(this);
        }

        private static final int LEFT=52, RIGHT=12, TOP=22, GAP=26, BOTTOM=20;
        private int plotWidth() { return Math.max(1,getWidth()-LEFT-RIGHT); }
        private long usAt(int x) { return Math.max(0,Math.min(duration,(long)((x-LEFT)/(double)plotWidth()*duration))); }
        private double xOf(long us) { return LEFT+us/(double)Math.max(1,duration)*plotWidth(); }

        private void seekTo(int x) {
            follow.setSelected(true);
            seek.accept(usAt(x));
        }
        private void hover(int x) {
            hoverX=x>=LEFT && x<=LEFT+plotWidth()?x:-1;
            repaint();
        }

        @Override public String getToolTipText(MouseEvent e) {
            if (trace.samples.isEmpty() || e.getX()<LEFT) return null;
            var s=trace.samples.get(trace.sampleAt(usAt(e.getX())));
            return "<html>"+ReplayWindow.time(s.us())+"<br>"
                +t("CPU {0}%  (script {1}%, display {2}%)",pct(s.cpu()),pct(s.script()),pct(s.ui()))+"<br>"
                +t("Memory {0} MB used of {1} MB",ReplayTrace.mb(s.used()),ReplayTrace.mb(s.committed()))+"<br>"
                +t("Garbage collections: {0} ({1} ms)",s.gcCount(),s.gcMs())+"</html>";
        }

        private String pct(float v) { return String.format(Locale.ROOT,"%.0f",v); }

        @Override protected void paintComponent(Graphics graphics) {
            var g=(Graphics2D)graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(UIManager.getColor("Panel.background"));
                g.fillRect(0,0,getWidth(),getHeight());
                int h=Math.max(20,(getHeight()-TOP-GAP-BOTTOM)/2);
                Rectangle cpu=new Rectangle(LEFT,TOP,plotWidth(),h), mem=new Rectangle(LEFT,TOP+h+GAP,plotWidth(),h);
                var samples=trace.samples;
                float cpuMax=100;
                long memMax=1;
                for (var s:samples) {
                    cpuMax=Math.max(cpuMax,s.cpu());
                    memMax=Math.max(memMax,s.committed());
                }
                cpuMax=(float)(Math.ceil(cpuMax/100)*100);
                frame(g,cpu,t("CPU (% of one core)"),String.format(Locale.ROOT,"%.0f",cpuMax),"0");
                frame(g,mem,t("Memory (MB)"),ReplayTrace.mb(memMax),"0");
                if (samples.isEmpty()) return;
                float top=cpuMax;
                series(g,cpu,CPU,s->s.cpu()/top);
                series(g,cpu,SCRIPT,s->s.script()/top);
                series(g,cpu,UI,s->s.ui()/top);
                long mm=memMax;
                series(g,mem,COMMITTED,s->s.committed()/(double)mm);
                series(g,mem,USED,s->s.used()/(double)mm);
                // garbage collections as ticks under the memory chart, script errors as red ticks on both
                int lastGc=samples.get(0).gcCount();
                g.setColor(COMMITTED);
                for (var s:samples) {
                    if (s.gcCount()>lastGc) {
                        int x=(int)xOf(s.us());
                        g.drawLine(x,mem.y+mem.height+2,x,mem.y+mem.height+6);
                    }
                    lastGc=s.gcCount();
                }
                g.setColor(ERROR);
                for (var e:trace.errors) {
                    int x=(int)xOf(e.us());
                    g.drawLine(x,cpu.y,x,cpu.y+5);
                    g.drawLine(x,mem.y,x,mem.y+5);
                }
                legend(g,cpu.y-5,CPU,t("Whole program"),SCRIPT,t("Script"),UI,t("Display"));
                legend(g,mem.y-5,USED,t("Used"),COMMITTED,t("Reserved"));
                int x=(int)Math.round(xOf(currentUs));
                g.setColor(new Color(0xE0,0x30,0x30));
                g.setStroke(new BasicStroke(1.5f));
                g.drawLine(x,cpu.y,x,mem.y+mem.height);
                if (hoverX>=0) {
                    g.setColor(new Color(0,0,0,70));
                    g.setStroke(new BasicStroke(1));
                    g.drawLine(hoverX,cpu.y,hoverX,mem.y+mem.height);
                }
                g.setColor(getForeground());
                g.drawString(ReplayWindow.time(0),LEFT,getHeight()-5);
                String end=ReplayWindow.time(duration);
                g.drawString(end,LEFT+plotWidth()-g.getFontMetrics().stringWidth(end),getHeight()-5);
            } finally { g.dispose(); }
        }

        private void frame(Graphics2D g,Rectangle r,String title,String top,String bottom) {
            g.setColor(Color.WHITE);
            g.fill(r);
            g.setColor(new Color(0xD0,0xD0,0xD0));
            g.draw(r);
            g.drawLine(r.x,r.y+r.height/2,r.x+r.width,r.y+r.height/2);
            g.setColor(getForeground());
            var fm=g.getFontMetrics();
            g.drawString(title,r.x,r.y-5);
            g.drawString(top,r.x-6-fm.stringWidth(top),r.y+fm.getAscent());
            g.drawString(bottom,r.x-6-fm.stringWidth(bottom),r.y+r.height);
        }

        /** Colour keys right-aligned just above the chart at y */
        private void legend(Graphics2D g,int y,Object... items) {
            var fm=g.getFontMetrics();
            int x=getWidth()-RIGHT;
            for (int i=items.length-2;i>=0;i-=2) {
                String text=(String)items[i+1];
                x-=fm.stringWidth(text)+18;
                g.setColor((Color)items[i]);
                g.fillRect(x,y-9,12,8);
                g.setColor(getForeground());
                g.drawString(text,x+15,y);
                x-=8;
            }
        }

        private void series(Graphics2D g,Rectangle r,Color color,java.util.function.ToDoubleFunction<ReplayTrace.Sample> value) {
            var path=new Path2D.Double();
            boolean first=true;
            for (var s:trace.samples) {
                double x=xOf(s.us()), y=r.y+r.height-Math.max(0,Math.min(1,value.applyAsDouble(s)))*r.height;
                if (first) path.moveTo(x,y); else path.lineTo(x,y);
                first=false;
            }
            g.setColor(color);
            g.setStroke(new BasicStroke(1.4f));
            g.draw(path);
        }
    }

    private static String t(String text,Object... args) { return International.t(text,args); }
}
