import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;

/** A flow layout whose preferred height follows the rows its components wrap into at the container's width. */
final class WrapLayout extends FlowLayout {
	private static final long serialVersionUID = 1L;
	WrapLayout(int align, int hgap, int vgap){ super(align, hgap, vgap); }
	@Override public Dimension preferredLayoutSize(java.awt.Container target){ return layoutSize(target, true); }
	@Override public Dimension minimumLayoutSize(java.awt.Container target){ Dimension d = layoutSize(target, false); d.width -= getHgap()+1; return d; }
	private Dimension layoutSize(java.awt.Container target, boolean preferred){
		synchronized(target.getTreeLock()){
			java.awt.Container c = target;
			while(c.getWidth()==0 && c.getParent()!=null) c = c.getParent(); // not laid out yet: the nearest sized ancestor's width
			int width = c.getWidth()==0 ? Integer.MAX_VALUE : c.getWidth();
			Insets in = target.getInsets();
			int hgap = getHgap(), vgap = getVgap(), max = width-(in.left+in.right+hgap*2);
			Dimension dim = new Dimension(0, 0); int rowWidth = 0, rowHeight = 0;
			for(Component m: target.getComponents()){
				if(!m.isVisible()) continue;
				Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
				if(rowWidth+d.width>max){ addRow(dim, rowWidth, rowHeight); rowWidth = 0; rowHeight = 0; }
				if(rowWidth!=0) rowWidth += hgap;
				rowWidth += d.width; rowHeight = Math.max(rowHeight, d.height);
			}
			addRow(dim, rowWidth, rowHeight);
			dim.width += in.left+in.right+hgap*2; dim.height += in.top+in.bottom+vgap*2;
			return dim;
		}
	}
	private void addRow(Dimension dim, int rowWidth, int rowHeight){
		dim.width = Math.max(dim.width, rowWidth);
		if(dim.height>0) dim.height += getVgap();
		dim.height += rowHeight;
	}
}
