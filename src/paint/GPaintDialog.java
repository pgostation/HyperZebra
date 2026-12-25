import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dialog.ModalExclusionType;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.util.ArrayList;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.EtchedBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

class ColorConvertDialog extends JFrame implements ActionListener {
	private static final long serialVersionUID = 1L;
	private PCARDFrame owner;
	private Color[] srcColorBest = new Color[16];
	private Color[] dstColorBest = new Color[16];
	private int near = 10;
	private BufferedImage save_bi;
	
	ColorConvertDialog(PCARDFrame owner) {
		super();
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		setModalExclusionType(ModalExclusionType.APPLICATION_EXCLUDE);
		this.owner = owner;
		getContentPane().setLayout(null);
		setTitle(PCARD.pc.intl.getDialogText("Color Convert"));

		//浮動選択があればそれに、無ければサーフェース全体に掛ける。どちらも1回のUndo単位
		GMenuPaint.setUndo();
		
		//閉じるボタンも「キャンセル」と同じ(見本を残さない)
		addWindowListener(new java.awt.event.WindowAdapter() {
			@Override public void windowClosing(java.awt.event.WindowEvent e) { cancel(); }
		});
		
		makeColors(30); //類似度の初期値30で開く
		
		DialogPlace.center(this, owner, 400, 320, 12);
		
		setResizable(false);
		setVisible(true);
	}

	private void makeColors(int near)
	{
		this.near = near;
		
		this.getContentPane().removeAll();
		this.getContentPane().repaint();

		this.getContentPane().setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		
		BufferedImage bi;
		if(owner.floating!=null)
		{
			if(save_bi==null) save_bi = owner.floating.image;
			bi = save_bi; //(見本に変えた絵からではなく、元の絵から色を拾う)
		}else{
			bi = owner.getSurface();
		}
		
		if(bi==null){
			return;
		}
		
		//代表色ピックアップ
		ArrayList<Color> srcColors = new ArrayList<Color>();
		ArrayList<Integer> srcColorCount = new ArrayList<Integer>();
		int width = bi.getWidth();
		int height = bi.getHeight();
		DataBuffer db = bi.getRaster().getDataBuffer();
		int lasti = -1;
		
		//含まれる色のリストを作成
		for(int v=0; v<height; v++){
			for(int h=0; h<width; h++){
				int d = db.getElem(h+v*width);
				if(((d>>24)&0xFF)==0) continue;//透明色は含まない
				Color c = new Color((d>>16)&0xFF, (d>>8)&0xFF, (d>>0)&0xFF);
				boolean isFound = false;
				if(lasti>=0 && isNearHSV(d, srcColors.get(lasti), near)){
					//既に見つけた色
					isFound = true;
					srcColorCount.set(lasti,srcColorCount.get(lasti)+1);
				}
				else{
					for(int i=0; i<srcColors.size(); i++)
					{
						if(isNear(d, srcColors.get(i), near)){
							isFound = true;
							srcColorCount.set(i,srcColorCount.get(i)+1);
							lasti = i;
							break;
						}
					}
					if(!isFound) {
						if(srcColors.size()>1024) break;
						srcColors.add(c);
						srcColorCount.add(1);
					}
				}
			}
		}
	
		//含まれる色を上位順に並べる。このとき上位にあるものと色相の差がある程度なければいけない。
		int[] srcColorCountBest = new int[16];
		for(int j=0; j<srcColorCountBest.length; j++)
		{
			srcColorCountBest[j] = 0;
			srcColorBest[j] = new Color(0,0,0);
			dstColorBest[j] = new Color(0,0,0);
		}

		for(int i=0; i<srcColorCount.size(); i++)
		{
			for(int j=0; j<srcColorCountBest.length; j++)
			{
				if(srcColorCountBest[j]<srcColorCount.get(i)){
					boolean nearColorFound = false;
					for(int m=0; m<j; m++){
						if(isNearHSV(srcColors.get(i), srcColorBest[m], near)){
							nearColorFound = true;
							/*srcColorBest[m] = srcColors.get(i);
							dstColorBest[m] = srcColors.get(i);
							srcColorCountBest[m] = srcColorCount.get(i);*/
							break;
						}
					}
					if(!nearColorFound){
						for(int k=srcColorCountBest.length-1; k>=j+1; k--){
							srcColorBest[k] = srcColorBest[k-1];
							dstColorBest[k] = dstColorBest[k-1];
							srcColorCountBest[k] = srcColorCountBest[k-1];
						}
						srcColorBest[j] = srcColors.get(i);
						dstColorBest[j] = srcColors.get(i);
						srcColorCountBest[j] = srcColorCount.get(i);
					}
					break;
				}
			}
		}
		
		//変更前の色ボタン
		for(int i=0; i<10; i++){
			if(srcColorCountBest[i]==0) break;
			JButton button = new JButton();
			BufferedImage icon_image = new BufferedImage(16,12,BufferedImage.TYPE_INT_RGB);
			Graphics icon_g = icon_image.createGraphics();
			icon_g.setColor(srcColorBest[i]);
			icon_g.fillRect(0,0,16,12);
			button.setIcon(new ImageIcon(icon_image));
			button.setName("srcColor "+i);
			button.setText(""+i);
			button.setBounds(40,10+25*i,60,20);
			button.setMargin(new Insets(0,0,0,0));
			button.addActionListener(this);
			getContentPane().add(button);
		}
	
		//変更後の色ボタン
		for(int i=0; i<10; i++){
			if(srcColorCountBest[i]==0) break;
			JButton button = new JButton();
			BufferedImage icon_image = new BufferedImage(16,12,BufferedImage.TYPE_INT_RGB);
			Graphics icon_g = icon_image.createGraphics();
			icon_g.setColor(srcColorBest[i]);
			icon_g.fillRect(0,0,16,12);
			button.setIcon(new ImageIcon(icon_image));
			button.setName("dstColor "+i);
			button.setText(""+i);
			button.setBounds(280,10+25*i,60,20);
			button.setMargin(new Insets(0,0,0,0));
			button.addActionListener(this);
			getContentPane().add(button);
		}

		//類似色判定を厳しくする、緩くするボタン
		{
			JButton button = new JButton(PCARD.pc.intl.getDialogText("Unite"));
			button.setBounds(130,100,100,25);
			button.setName("Unite");
			button.addActionListener(this);
			getContentPane().add(button);
		}
		{
			JButton button = new JButton(PCARD.pc.intl.getDialogText("Divide"));
			button.setBounds(130,150,100,25);
			button.setName("Divide");
			button.addActionListener(this);
			getContentPane().add(button);
		}
		
		//ok, cancel
		{
			JButton button = new JButton(PCARD.pc.intl.getDialogText("OK"));
			button.setBounds(200,270,100,25);
			button.setName("OK");
			button.addActionListener(this);
			getContentPane().add(button);
		}
		{
			JButton button = new JButton(PCARD.pc.intl.getDialogText("Cancel"));
			button.setBounds(90,270,100,25);
			button.setName("Cancel");
			button.addActionListener(this);
			getContentPane().add(button);
		}		
		
		this.getContentPane().setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
	}
	

	private final boolean isNear(int argb, Color color, int near){
		if(Math.abs(color.getRed()-((argb>>16)&0xFF))>near){
			return false;
		}
		if(Math.abs(color.getGreen()-((argb>>8)&0xFF))>near){
			return false;
		}
		if(Math.abs(color.getBlue()-((argb>>0)&0xFF))>near){
			return false;
		}
		return true;
	}

	
	private final boolean isNearHSV(Color color1, Color color2, int near){
		float[] hsb1 = Color.RGBtoHSB(color1.getRed(), color1.getGreen(), color1.getBlue(), null);
		float[] hsb2 = Color.RGBtoHSB(color2.getRed(), color2.getGreen(), color2.getBlue(), null);
		
		float d = 5*Math.abs(hsb1[0] - hsb2[0])*Math.max(0.0f, hsb1[1]+hsb2[1]-0.1f)*Math.max(0.0f, hsb1[2]+hsb2[2]-0.1f)
		+ 3*Math.abs(hsb1[1] - hsb2[1])*Math.max(0.0f, hsb1[2]+hsb2[2]-0.1f)
		+ 2*Math.abs(hsb1[2] - hsb2[2]);
		
		if((int)(d*30)>near) return false;
		return true;
	}

	
	private final boolean isNearHSV(int color1, Color color2, int near){
		float[] hsb1 = Color.RGBtoHSB((color1>>16)&0xFF, (color1>>8)&0xFF, (color1>>0)&0xFF, null);
		float[] hsb2 = Color.RGBtoHSB(color2.getRed(), color2.getGreen(), color2.getBlue(), null);

		float d = 5*Math.abs(hsb1[0] - hsb2[0])*Math.max(0.0f, hsb1[1]+hsb2[1]-0.1f)*Math.max(0.0f, hsb1[2]+hsb2[2]-0.1f)
		+ 3*Math.abs(hsb1[1] - hsb2[1])*Math.max(0.0f, hsb1[2]+hsb2[2]-0.1f)
		+ 2*Math.abs(hsb1[2] - hsb2[2]);
		
		if((int)(d*30)>near) return false;
		return true;
	}


	@Override
	public void actionPerformed(ActionEvent e) {
		String name = ((JButton)e.getSource()).getName();
		String cmd = name; //(the parts' names are not translated)
		if(cmd!=null && cmd.equals("Cancel")){
			cancel();
			return;
		}
		else if(cmd!=null && cmd.equals("Divide")){
			makeColors(near/2+2);
		}
		else if(cmd!=null && cmd.equals("Unite")){
			makeColors((near-2)*2);
		}
		
		//キャプチャでの色選択を実現するために別スレッド
		ColorConvertThread thread = new ColorConvertThread(this, name, cmd, e);
		thread.start();
	}
	
	//見本をやめて元の絵に戻し、閉じる
	private void cancel(){
		if(save_bi!=null && owner.floating!=null) owner.floating.replaceImage(save_bi);
		PaintTool.endPreview();
		this.dispose();
		owner.mainPane.repaint();
	}
	
	class ColorConvertThread extends Thread {
		ColorConvertDialog owner;
		String name;
		String cmd;
		ActionEvent e;
		
		ColorConvertThread(ColorConvertDialog owner, String name, String cmd, ActionEvent e){
			super();
			this.owner = owner;
			this.name = name;
			this.cmd = cmd;
			this.e = e;
		}
		
		public void run(){
			//色の選択(画面キャプチャ)はこのスレッドで行い、画像バッファと
			//Swingコンポーネントの変更はEDTで行う
			chooseColor();
			PCARD.runOnEDT(this::applyColors);
		}

		private void chooseColor(){
			if(name.startsWith("src")){
				int number = Integer.valueOf(name.split(" ")[1]);
				//Color col = JColorChooser.showDialog(PaintTool.owner, "Source Color", srcColorBest[number] );
				Color col = GColorDialog.getColor(null, srcColorBest[number], true);
				if(col != null){
					srcColorBest[number] = col;
					BufferedImage icon_image = new BufferedImage(16,12,BufferedImage.TYPE_INT_RGB);
					Graphics icon_g = icon_image.createGraphics();
					icon_g.setColor(srcColorBest[number]);
					icon_g.fillRect(0,0,16,12);
					PCARD.runOnEDT(() -> ((JButton)e.getSource()).setIcon(new ImageIcon(icon_image)));
				}
			}
			else if(name.startsWith("dst")){
				int number = Integer.valueOf(name.split(" ")[1]);
				//Color col = JColorChooser.showDialog(PaintTool.owner, "Destination Color", dstColorBest[number] );
				Color col = GColorDialog.getColor(null, dstColorBest[number], true);
				if(col != null){
					dstColorBest[number] = col;
					BufferedImage icon_image = new BufferedImage(16,12,BufferedImage.TYPE_INT_RGB);
					Graphics icon_g = icon_image.createGraphics();
					icon_g.setColor(dstColorBest[number]);
					icon_g.fillRect(0,0,16,12);
					PCARD.runOnEDT(() -> ((JButton)e.getSource()).setIcon(new ImageIcon(icon_image)));
				}
			}
		}

		private void applyColors(){
			if(owner.owner.floating!=null)
			{
				if(save_bi==null) save_bi = owner.owner.floating.image; //(開いてから範囲を選んだ)
				//見本でもOKでも、元の絵を新しいバッファに写して変換する(見本の絵にもう一度掛けない)
				BufferedImage bi2 = new BufferedImage(save_bi.getWidth(), save_bi.getHeight(), BufferedImage.TYPE_INT_ARGB);
				Graphics2D dst_g = bi2.createGraphics();
				dst_g.setComposite(AlphaComposite.getInstance(AlphaComposite.CLEAR, 0.0f));
				Rectangle2D.Double rect = new Rectangle2D.Double(0,0,save_bi.getWidth(), save_bi.getHeight());
				dst_g.fill(rect);
				dst_g = bi2.createGraphics();
				dst_g.drawImage(save_bi, 0, 0, null);

				//操作
				DataBuffer surbuf = bi2.getRaster().getDataBuffer();
				int width = bi2.getWidth();
				int height = bi2.getHeight();
				float[] srchsb = new float[3];
				float[] dsthsb = new float[3];
				float[] colhsb = new float[3];
				for(int v=0; v<height; v++){
					for(int h=0; h<width; h++){
						int c = surbuf.getElem(h+v*width);
						//srcColorBestに近い色相があれば色を変換
						for(int i=0; i<srcColorBest.length; i++){
							if(isNearHSV(c, srcColorBest[i], near+2) && !dstColorBest[i].equals(srcColorBest[i])){
								Color.RGBtoHSB(srcColorBest[i].getRed(), srcColorBest[i].getGreen(), srcColorBest[i].getBlue(), srchsb);
								Color.RGBtoHSB(dstColorBest[i].getRed(), dstColorBest[i].getGreen(), dstColorBest[i].getBlue(), dsthsb);
								Color.RGBtoHSB((c>>16)&0xFF, (c>>8)&0xFF, (c>>0)&0xFF, colhsb);
								float cols = colhsb[1]+dsthsb[1]-srchsb[1];
								if(cols<0.0f) cols = 0.0f;
								else if(cols>1.0f) cols = 1.0f;
								float colb = colhsb[2]+dsthsb[2]-srchsb[2];
								if(colb<0.0f) colb = 0.0f;
								else if(colb>1.0f) colb = 1.0f;
								float colh = colhsb[0]+dsthsb[0]-srchsb[0];
								if(srchsb[0] < 0.2){
									colh = dsthsb[0];
								}
								Color newcolor = Color.getHSBColor(colh, cols, colb);
								int d = (c&0xFF000000) + (newcolor.getRed()<<16) + (newcolor.getGreen()<<8) +(newcolor.getBlue());
								surbuf.setElem(h+v*width, d);
								break;
							}
						}
					}
				}
				
				//選択領域を新しくする
				owner.owner.floating.replaceImage(bi2);
				if(cmd.equals("OK")){
					MyPanel.invalidateBlendCache();
					owner.dispose();//this.dispose();
				}
				owner.owner.mainPane.repaint();
			}
			else{
				//サーフェース全体
				
				//まず作業用バッファにコピー
				BufferedImage bi = new BufferedImage(owner.owner.getSurface().getWidth(), owner.owner.getSurface().getHeight(), BufferedImage.TYPE_INT_ARGB);
				Graphics2D dst_g = bi.createGraphics();
				dst_g.setComposite(AlphaComposite.Src);
				dst_g.drawImage(owner.owner.getSurface(),0,0,null);
				dst_g.dispose();
				
				//操作(HSB空間での平行移動)
				DataBuffer surbuf = bi.getRaster().getDataBuffer();
				int width = bi.getWidth();
				int height = bi.getHeight();
				float[] srchsb = new float[3];
				float[] dsthsb = new float[3];
				float[] colhsb = new float[3];
				for(int v=0; v<height; v++){
					for(int h=0; h<width; h++){
						int c = surbuf.getElem(h+v*width);
						//srcColorBestに近い色相があれば色を変換
						for(int i=0; i<srcColorBest.length; i++){
							if(isNearHSV(c, srcColorBest[i], near+2) && !dstColorBest[i].equals(srcColorBest[i])){
								Color.RGBtoHSB(srcColorBest[i].getRed(), srcColorBest[i].getGreen(), srcColorBest[i].getBlue(), srchsb);
								Color.RGBtoHSB(dstColorBest[i].getRed(), dstColorBest[i].getGreen(), dstColorBest[i].getBlue(), dsthsb);
								Color.RGBtoHSB((c>>16)&0xFF, (c>>8)&0xFF, (c>>0)&0xFF, colhsb);
								float cols = colhsb[1]+dsthsb[1]-srchsb[1];
								if(cols<0.0f) cols = 0.0f;
								else if(cols>1.0f) cols = 1.0f;
								float colb = colhsb[2]+dsthsb[2]-srchsb[2];
								if(colb<0.0f) colb = 0.0f;
								else if(colb>1.0f) colb = 1.0f;
								float colh = colhsb[0]+dsthsb[0]-srchsb[0];
								if(srchsb[0] < 0.2){
									colh = dsthsb[0];
								}
								Color newcolor = Color.getHSBColor(colh, cols, colb);
								int d = (c&0xFF000000) + (newcolor.getRed()<<16) + (newcolor.getGreen()<<8) +(newcolor.getBlue());
								surbuf.setElem(h+v*width, d);
								break;
							}
						}
					}
				}
				/*for(int v=0; v<height; v++){ //RGBでの平行移動
					for(int h=0; h<width; h++){
						int c = surbuf.getElem(h+v*width);
						int srcred = (c>>16)&0x00FF;
						int srcgreen = (c>>8)&0x00FF;
						int srcblue = (c>>0)&0x00FF;
						//srcColorBestに近い色相があれば色を変換
						for(int i=0; i<srcColorBest.length; i++){
							if(isNearHSV(c, srcColorBest[i], near+2) && !dstColorBest[i].equals(srcColorBest[i])){
								int dstred = srcred + dstColorBest[i].getRed() - srcColorBest[i].getRed();
								int dstgreen = srcgreen + dstColorBest[i].getGreen() - srcColorBest[i].getGreen();
								int dstblue = srcblue + dstColorBest[i].getBlue() - srcColorBest[i].getBlue();
								if(dstred>0xFF) dstred = 0xFF;
								else if(dstred<0) dstred = 0;
								if(dstgreen>0xFF) dstgreen = 0xFF;
								else if(dstgreen<0) dstgreen = 0;
								if(dstblue>0xFF) dstblue = 0xFF;
								else if(dstblue<0) dstblue = 0;
								int d = (c&0xFF000000) + ((0x00FF&dstred)<<16) + ((0x00FF&dstgreen)<<8) + (0x00FF&dstblue);
								surbuf.setElem(h+v*width, d);
								break;
							}
						}
					}
				}*/
				if(cmd.equals("OK")){
					//確定: 変換結果をサーフェースにする
					PaintTool.endPreview();
					owner.owner.setSurface(bi);
					owner.dispose();//this.dispose();
					owner.owner.mainPane.repaint();
					return;
				}
				
				//プレビュー: 変換結果を一時レイヤーとしてサーフェースの上に重ねる
				//(サーフェース自体は確定するまで変えない)
				owner.owner.previewBuf = bi;
				owner.owner.previewAlpha = 1.0f;
				owner.owner.previewVisible = true;
				owner.owner.mainPane.repaint();
			}
			
		}
	}
}


class EmbossDialog extends JFrame implements ActionListener {
	private static final long serialVersionUID = 1L;
	private PCARDFrame owner;
	
	EmbossDialog(PCARDFrame owner) {
		super();
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		setModalExclusionType(ModalExclusionType.APPLICATION_EXCLUDE);
		this.owner = owner;
		getContentPane().setLayout(new BorderLayout());
		setTitle(PCARD.pc.intl.getDialogText("Emboss"));
		
		SetDialogContents();
		
		DialogPlace.center(this, owner, 480, 480, -20);
		//閉じるボタンも「キャンセル」と同じ(見本を残さない)
		addWindowListener(new java.awt.event.WindowAdapter() {
			@Override public void windowClosing(java.awt.event.WindowEvent e) { cancel(); }
		});
		
		setResizable(false);
		setVisible(true);
		
		previewImage("");
	}

	private void SetDialogContents()
	{
		this.getContentPane().removeAll();
		
		if(owner.floating==null)
		{
			GMenuPaint.doMenu("Select All");
		}
		if(saveImage==null) GMenuPaint.setUndo(); //プレビューの前に1回だけ
		
		JPanel mainpanel = new JPanel();
		mainpanel.setLayout(new GridLayout(2,2));
		getContentPane().add("Center", mainpanel);
		
		//厚み -on/off
		//--明るさの変化(0-128)
		//--端からの距離(0-32)
		//--方向(x,y)
		{
			JPanel panel = new JPanel();
			panel.setLayout(new GridLayout(4,1));
			Border aquaBorder = UIManager.getBorder("TitledBorder.aquaVariant");
			if(aquaBorder==null){
				aquaBorder = new EtchedBorder();
			}
			panel.setBorder( new TitledBorder( aquaBorder, PCARD.pc.intl.getDialogText("Thickness") ) );
			mainpanel.add(panel);

			{
				JCheckBox chkbox = new JCheckBox(PCARD.pc.intl.getDialogText("Use"));
				chkbox.setName("Thick-Use");
				chkbox.setPreferredSize(new Dimension(180,24));
				chkbox.setSelected(useThick);
				chkbox.addActionListener(this);
				panel.add(chkbox);
			}

			{
				String name = PCARD.pc.intl.getDialogText("Brightness ");
				String[] value = new String[]{name+"0",name+"1",name+"2",name+"3",name+"4",name+"5",name+"6",name+"7",name+"8"};
				JComboBox<String> combo = new JComboBox<>(value);
				combo.setName("Thick-Brightness");
				combo.setSelectedIndex(thickBright);
				combo.setMaximumRowCount(16);
				combo.setEnabled(useThick);
				combo.addActionListener(this);
				panel.add(combo);
			}
			
			{
				String name = PCARD.pc.intl.getDialogText("Width ");
				String[] value = new String[]{name+"0",name+"1",name+"2",name+"3",name+"4",name+"5",name+"6",name+"7",name+"8",name+"9",name+"10"};
				JComboBox<String> combo = new JComboBox<>(value);
				combo.setName("Thick-Width");
				combo.setSelectedIndex(thickWidth);
				combo.setMaximumRowCount(16);
				combo.setEnabled(useThick);
				combo.addActionListener(this);
				panel.add(combo);
			}

			JPanel arrowpanel = new JPanel();
			arrowpanel.setLayout(new BoxLayout(arrowpanel, BoxLayout.X_AXIS));
			arrowpanel.setOpaque(false);
			panel.add(arrowpanel);
			
			{
				JToggleButton button = new JToggleButton("◀");
				button.setName("Thick-Left");
				button.setPreferredSize(new Dimension(32,25));
				button.setEnabled(useThick);
				button.setSelected(thickLeft);
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JToggleButton button = new JToggleButton("▶");
				button.setName("Thick-Right");
				button.setPreferredSize(new Dimension(32,25));
				button.setEnabled(useThick);
				button.setSelected(thickRight);
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JToggleButton button = new JToggleButton("▲");
				button.setName("Thick-Up");
				button.setPreferredSize(new Dimension(32,25));
				button.setEnabled(useThick);
				button.setSelected(thickUp);
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JToggleButton button = new JToggleButton("▼");
				button.setName("Thick-Down");
				button.setPreferredSize(new Dimension(32,25));
				button.setEnabled(useThick);
				button.setSelected(thickDown);
				button.addActionListener(this);
				arrowpanel.add(button);
			}
		}

		//グラデーション -on/off
		//--明るさの変化(0-128)
		//--方向(0-360)
		{
			JPanel panel = new JPanel();
			panel.setLayout(new GridLayout(4,1));
			Border aquaBorder = UIManager.getBorder("TitledBorder.aquaVariant");
			if(aquaBorder==null){
				aquaBorder = new EtchedBorder();
			}
			panel.setBorder( new TitledBorder( aquaBorder, PCARD.pc.intl.getDialogText("Gradation") ) );
			mainpanel.add(panel);

			{
				JCheckBox chkbox = new JCheckBox(PCARD.pc.intl.getDialogText("Use"));
				chkbox.setName("Gradation-Use");
				chkbox.setPreferredSize(new Dimension(180,24));
				chkbox.setSelected(useGrad);
				chkbox.addActionListener(this);
				panel.add(chkbox);
			}

			{
				String name = PCARD.pc.intl.getDialogText("Brightness ");
				String[] value = new String[]{name+"0",name+"1",name+"2",name+"3",name+"4",name+"5",name+"6",name+"7",name+"8"};
				JComboBox<String> combo = new JComboBox<>(value);
				combo.setName("Gradation-Brightness");
				combo.setSelectedIndex(gradBright);
				combo.setMaximumRowCount(16);
				combo.setEnabled(useGrad);
				combo.addActionListener(this);
				panel.add(combo);
			}

			JPanel arrowpanel = new JPanel();
			arrowpanel.setLayout(new BoxLayout(arrowpanel, BoxLayout.X_AXIS));
			arrowpanel.setOpaque(false);
			panel.add(arrowpanel);
			
			{
				JButton button = new JButton("◀");
				button.setName("Gradation-Left");
				button.setPreferredSize(new Dimension(32,25));
				button.setEnabled(useGrad);
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JButton button = new JButton("▶");
				button.setName("Gradation-Right");
				button.setPreferredSize(new Dimension(32,25));
				button.setEnabled(useGrad);
				button.addActionListener(this);
				arrowpanel.add(button);
			}
		}

		//ハイライト -on/off
		//--検出強度
		//--明るさの変化(0-128)
		//--範囲(0-16)
		//--オフセット(x,y)
		{
			JPanel panel = new JPanel();
			panel.setLayout(new GridLayout(4,1));
			Border aquaBorder = UIManager.getBorder("TitledBorder.aquaVariant");
			if(aquaBorder==null){
				aquaBorder = new EtchedBorder();
			}
			panel.setBorder( new TitledBorder( aquaBorder, PCARD.pc.intl.getDialogText("Highlight") ) );
			mainpanel.add(panel);

			{
				JCheckBox chkbox = new JCheckBox(PCARD.pc.intl.getDialogText("Use"));
				chkbox.setName("Highlight-Use");
				chkbox.setPreferredSize(new Dimension(180,24));
				chkbox.setSelected(useHighlight);
				chkbox.addActionListener(this);
				panel.add(chkbox);
			}

			{
				String name = PCARD.pc.intl.getDialogText("Brightness ");
				String[] value = new String[]{name+"0",name+"1",name+"2",name+"3",name+"4",name+"5",name+"6",name+"7",name+"8"};
				JComboBox<String> combo = new JComboBox<>(value);
				combo.setName("Highlight-Brightness");
				combo.setEnabled(useHighlight);
				combo.setSelectedIndex(highlBright);
				combo.setMaximumRowCount(16);
				combo.addActionListener(this);
				panel.add(combo);
			}
			
			{
				String name = PCARD.pc.intl.getDialogText("Area ");
				String[] value = new String[]{name+"0",name+"1",name+"2",name+"3",name+"4",name+"5",name+"6",name+"7",name+"8"};
				JComboBox<String> combo = new JComboBox<>(value);
				combo.setName("Highlight-Area");
				combo.setEnabled(useHighlight);
				combo.setSelectedIndex(highlArea);
				combo.setMaximumRowCount(16);
				combo.addActionListener(this);
				panel.add(combo);
			}

			JPanel arrowpanel = new JPanel();
			arrowpanel.setLayout(new BoxLayout(arrowpanel, BoxLayout.X_AXIS));
			arrowpanel.setOpaque(false);
			panel.add(arrowpanel);
			
			{
				JButton button = new JButton("◀");
				button.setName("Highlight-Left");
				button.setEnabled(useHighlight);
				button.setPreferredSize(new Dimension(32,25));
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JButton button = new JButton("▶");
				button.setName("Highlight-Right");
				button.setEnabled(useHighlight);
				button.setPreferredSize(new Dimension(32,25));
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JButton button = new JButton("▲");
				button.setName("Highlight-Up");
				button.setEnabled(useHighlight);
				button.setPreferredSize(new Dimension(32,25));
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JButton button = new JButton("▼");
				button.setName("Highlight-Down");
				button.setEnabled(useHighlight);
				button.setPreferredSize(new Dimension(32,25));
				button.addActionListener(this);
				arrowpanel.add(button);
			}
		}

		//映り込み -on/off
		//--種類 (直線/弧)
		//--明るさの変化(0-128)
		//--オフセット(x,y)
		//--傾き(0-360)
		{
			JPanel panel = new JPanel();
			panel.setLayout(new GridLayout(4,1));
			Border aquaBorder = UIManager.getBorder("TitledBorder.aquaVariant");
			if(aquaBorder==null){
				aquaBorder = new EtchedBorder();
			}
			panel.setBorder( new TitledBorder( aquaBorder, PCARD.pc.intl.getDialogText("Reflection") ) );
			mainpanel.add(panel);

			{
				String[] value = new String[]{
						PCARD.pc.intl.getDialogText("None"), 
						PCARD.pc.intl.getDialogText("Line"), 
						PCARD.pc.intl.getDialogText("Curve"), 
						PCARD.pc.intl.getDialogText("Fit")};
				JComboBox<String> combo = new JComboBox<>(value);
				combo.setName("Reflection-Style");
				combo.setSelectedIndex(reflStyle);
				combo.addActionListener(this);
				panel.add(combo);
			}

			{
				String name = PCARD.pc.intl.getDialogText("Brightness ");
				String[] value = new String[]{name+"0",name+"1",name+"2",name+"3",name+"4",name+"5",name+"6",name+"7",name+"8"};
				JComboBox<String> combo = new JComboBox<>(value);
				combo.setName("Reflection-Brightness");
				combo.setSelectedIndex(reflBright);
				combo.setEnabled(reflStyle!=0);
				combo.setMaximumRowCount(16);
				combo.addActionListener(this);
				panel.add(combo);
			}

			{
				String name = PCARD.pc.intl.getDialogText("Angle ");
				String[] value = new String[36];
				for(int i=0; i<36; i++){
					value[i] = name+Integer.toString(i*10);
				}
				JComboBox<String> combo = new JComboBox<>(value);
				combo.setName("Reflection-Angle");
				combo.setSelectedIndex(reflAngle);
				combo.setEnabled(reflStyle!=0);
				combo.setMaximumRowCount(16);
				combo.addActionListener(this);
				panel.add(combo);
			}

			JPanel arrowpanel = new JPanel();
			arrowpanel.setLayout(new BoxLayout(arrowpanel, BoxLayout.X_AXIS));
			arrowpanel.setOpaque(false);
			panel.add(arrowpanel);
			
			{
				JButton button = new JButton("◀");
				button.setName("Reflection-Left");
				button.setEnabled(reflStyle!=0);
				button.setPreferredSize(new Dimension(32,25));
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JButton button = new JButton("▶");
				button.setName("Reflection-Right");
				button.setEnabled(reflStyle!=0);
				button.setPreferredSize(new Dimension(32,25));
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JButton button = new JButton("▲");
				button.setName("Reflection-Up");
				button.setEnabled(reflStyle!=0);
				button.setPreferredSize(new Dimension(32,25));
				button.addActionListener(this);
				arrowpanel.add(button);
			}
			{
				JButton button = new JButton("▼");
				button.setName("Reflection-Down");
				button.setEnabled(reflStyle!=0);
				button.setPreferredSize(new Dimension(32,25));
				button.addActionListener(this);
				arrowpanel.add(button);
			}
		}
		
		//影は別のダイアログで。

		JPanel okpanel = new JPanel();
		getContentPane().add("South", okpanel);
		
		//ok, cancel
		{
			JButton button = new JButton(PCARD.pc.intl.getDialogText("Cancel"));
			button.setBounds(90,270,100,25);
			button.setName("Cancel");
			button.addActionListener(this);
			okpanel.add(button);
		}
		{
			JButton button = new JButton(PCARD.pc.intl.getDialogText("OK"));
			button.setBounds(200,270,100,25);
			button.setName("OK");
			button.addActionListener(this);
			okpanel.add(button);
		}
		
		this.getContentPane().repaint();
		this.setVisible(true);
	}
	
	private BufferedImage saveImage;

	private void cancel(){
		if(saveImage!=null && owner.floating!=null) owner.floating.replaceImage(saveImage);
		dispose();
		owner.mainPane.repaint();
	}
	
	private boolean useThick = true;
	private int thickBright = 3;
	private int thickWidth = 2;
	private boolean thickUp = true;
	private boolean thickDown = true;
	private boolean thickLeft = true;
	private boolean thickRight = true;

	private boolean useGrad = true;
	private int gradBright = 3;
	private float gradAngle = 0.0f;

	private boolean useHighlight = true;
	private int highlBright = 3;
	private int highlArea = 3;
	private Point highlOffset = new Point(0,0);
	
	private int reflStyle = 1; //なし, 直線, 弧, 形に合わせる
	private int reflBright = 3;
	private int reflAngle = 3; //10度ずつ
	private Point reflOffset = new Point(0,0);
	
	@Override
	public void actionPerformed(ActionEvent e) {
		String name = ((JComponent)e.getSource()).getName();
		String cmd = name; //(the parts' names are not translated)

		if(cmd==null) return;
		
		if(cmd.equals("Cancel")){
			cancel();
			return;
		}
		else if(cmd.equals("Thick-Use")){
			useThick = ((JCheckBox)e.getSource()).isSelected();
			SetDialogContents();
		}
		else if(cmd.equals("Thick-Brightness")){
			thickBright = ((JComboBox)e.getSource()).getSelectedIndex();
			SetDialogContents();
		}
		else if(cmd.equals("Thick-Width")){
			thickWidth = ((JComboBox)e.getSource()).getSelectedIndex();
			SetDialogContents();
		}
		else if(cmd.equals("Thick-Up")){
			thickUp = ((JToggleButton)e.getSource()).isSelected();
		}
		else if(cmd.equals("Thick-Down")){
			thickDown = ((JToggleButton)e.getSource()).isSelected();
		}
		else if(cmd.equals("Thick-Left")){
			thickLeft = ((JToggleButton)e.getSource()).isSelected();
		}
		else if(cmd.equals("Thick-Right")){
			thickRight = ((JToggleButton)e.getSource()).isSelected();
		}
		else if(cmd.equals("Gradation-Use")){
			useGrad = ((JCheckBox)e.getSource()).isSelected();
			SetDialogContents();
		}
		else if(cmd.equals("Gradation-Brightness")){
			gradBright = ((JComboBox)e.getSource()).getSelectedIndex();
			SetDialogContents();
		}
		else if(cmd.equals("Gradation-Left")){
			gradAngle+=Math.PI/18.0;
		}
		else if(cmd.equals("Gradation-Right")){
			gradAngle-=Math.PI/18.0;
		}
		else if(cmd.equals("Highlight-Use")){
			useHighlight = ((JCheckBox)e.getSource()).isSelected();
			SetDialogContents();
		}
		else if(cmd.equals("Highlight-Brightness")){
			highlBright = ((JComboBox)e.getSource()).getSelectedIndex();
			SetDialogContents();
		}
		else if(cmd.equals("Highlight-Area")){
			highlArea = ((JComboBox)e.getSource()).getSelectedIndex();
			SetDialogContents();
		}
		else if(cmd.equals("Highlight-Up")){
			highlOffset.y--;
		}
		else if(cmd.equals("Highlight-Down")){
			highlOffset.y++;
		}
		else if(cmd.equals("Highlight-Left")){
			highlOffset.x--;
		}
		else if(cmd.equals("Highlight-Right")){
			highlOffset.x++;
		}
		else if(cmd.equals("Reflection-Style")){
			reflStyle = ((JComboBox)e.getSource()).getSelectedIndex();
			SetDialogContents();
		}
		else if(cmd.equals("Reflection-Brightness")){
			reflBright = ((JComboBox)e.getSource()).getSelectedIndex();
			SetDialogContents();
		}
		else if(cmd.equals("Reflection-Angle")){
			reflAngle = ((JComboBox)e.getSource()).getSelectedIndex();
			SetDialogContents();
		}
		else if(cmd.equals("Reflection-Up")){
			reflOffset.y--;
		}
		else if(cmd.equals("Reflection-Down")){
			reflOffset.y++;
		}
		else if(cmd.equals("Reflection-Left")){
			reflOffset.x--;
		}
		else if(cmd.equals("Reflection-Right")){
			reflOffset.x++;
		}
		
		this.getContentPane().setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

		previewImage(cmd);
	}
	
	
	//絵のある(透明でない)範囲。何も無ければnull
	private static Rectangle opaqueBounds(BufferedImage img){
		DataBuffer db = img.getRaster().getDataBuffer();
		int w = img.getWidth(), h = img.getHeight(), left = w, top = h, right = -1, bottom = -1;
		for(int y=0; y<h; y++) for(int x=0; x<w; x++){
			if((db.getElem(x+y*w)&0xFF000000)==0) continue;
			left = Math.min(left, x); right = Math.max(right, x);
			top = Math.min(top, y); bottom = y;
		}
		return right<0 ? null : new Rectangle(left, top, right-left+1, bottom-top+1);
	}
	//矢印1回で動く画素数(大きな絵では大きく)
	private static int arrowStep(Rectangle r){
		return Math.max(1, Math.min(r.width, r.height)/40);
	}
	//0..1の割合だけ白に近づける(透明度はそのまま)
	private static int lighter(int c, double white){
		int r = (c>>16)&0xFF, g = (c>>8)&0xFF, b = c&0xFF;
		r += (int)Math.round((255-r)*white); g += (int)Math.round((255-g)*white); b += (int)Math.round((255-b)*white);
		return (c&0xFF000000) | r<<16 | g<<8 | b;
	}

	//てかり: 絵の上寄りに、縁に向かって消えていく明るい楕円。bright(0-8)は明るさ、area(0-8)は広さ
	static void highlight(BufferedImage src, BufferedImage dst, int bright, int area, Point offset){
		Rectangle r = opaqueBounds(src);
		if(r==null || bright<=0) return;
		DataBuffer db = dst.getRaster().getDataBuffer();
		int w = dst.getWidth(), h = dst.getHeight(), step = arrowStep(r);
		double cx = r.x + r.width/2.0 + offset.x*step, cy = r.y + r.height*0.28 + offset.y*step;
		double rx = Math.max(1.5, r.width*(0.12+0.07*area)), ry = Math.max(1.5, r.height*(0.08+0.05*area));
		double strongest = bright/8.0*0.95;
		for(int y=0; y<h; y++) for(int x=0; x<w; x++){
			int c = db.getElem(x+y*w);
			if((c&0xFF000000)==0) continue;
			double dx = (x+0.5-cx)/rx, dy = (y+0.5-cy)/ry, d = dx*dx+dy*dy;
			if(d>=1.0) continue;
			db.setElem(x+y*w, lighter(c, strongest*(1.0-d)*(1.0-d)));
		}
	}

	//映り込み: 絵の半分が、境目をはっきり残して明るくなる。style 1=直線の境目、2=弧の境目、3=絵の形を内側に縮めたもの。
	//angle(度)が0なら上半分、時計回りに傾く。bright(0-8)は明るさ
	static void reflection(BufferedImage src, BufferedImage dst, int style, int bright, int angle, Point offset){
		Rectangle r = opaqueBounds(src);
		if(r==null || style<=0 || bright<=0) return;
		DataBuffer sb = src.getRaster().getDataBuffer(), db = dst.getRaster().getDataBuffer();
		int w = dst.getWidth(), h = dst.getHeight(), step = arrowStep(r);
		double mx = r.x + r.width/2.0, my = r.y + r.height/2.0, ox = offset.x*step, oy = offset.y*step;
		double nx = Math.sin(Math.toRadians(angle)), ny = -Math.cos(Math.toRadians(angle)); //明るい側へ向かう向き
		double deep = Math.max(1.0, (r.width*Math.abs(nx) + r.height*Math.abs(ny))/2.0); //境目から端まで
		double wide = Math.max(1.0, (r.width*Math.abs(ny) + r.height*Math.abs(nx))/2.0);
		double strongest = bright/8.0*0.8;
		final double inner = 0.84;
		for(int y=0; y<h; y++) for(int x=0; x<w; x++){
			int c = db.getElem(x+y*w);
			if((c&0xFF000000)==0) continue;
			double dx = x+0.5-mx-ox, dy = y+0.5-my-oy;
			double s = (dx*nx + dy*ny)/deep, along = (dx*-ny + dy*nx)/wide;
			double edge = style==2 ? 0.55*along*along-0.3 : 0.0;
			if(s<=edge) continue;
			if(style==3){
				int ix = (int)Math.floor(mx+dx/inner), iy = (int)Math.floor(my+dy/inner);
				if(ix<0 || iy<0 || ix>=src.getWidth() || iy>=src.getHeight() || (sb.getElem(ix+iy*src.getWidth())&0xFF000000)==0) continue;
			}
			db.setElem(x+y*w, lighter(c, strongest*(0.4+0.6*Math.min(1.0, s-edge))));
		}
	}

	private void previewImage(String cmd)
	{
		if(owner.floating==null) return;
		BufferedImage srcimg = saveImage;
		if(saveImage==null){
			srcimg = owner.floating.image;
			saveImage = srcimg;
		}
		//浮動選択の絵は選択範囲ぴったりの大きさ
		Rectangle srcRect = new Rectangle(0, 0, srcimg.getWidth(), srcimg.getHeight());
		
		BufferedImage newimg = new BufferedImage(srcimg.getWidth(), srcimg.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D newg = newimg.createGraphics();
		newg.setComposite(AlphaComposite.getInstance(AlphaComposite.CLEAR, 0.0f));
		newg.fillRect(0,0,newimg.getWidth(), newimg.getHeight());

		DataBuffer srcdb = srcimg.getRaster().getDataBuffer();
		int width = srcimg.getWidth();
		//int height = srcimg.getHeight();
		
		/*if(useThick){
			//Thickness
			//輪郭に近い部分は暗く、離れたところは明るい
			int realThickWidth = new int[]{1,2,3,4,6,8,10,14,20,30,50}[thickWidth];
			for(int i=0; i<realThickWidth; i++){
				for(int y=srcRect.y; y<srcRect.y+srcRect.height; y++){
					for(int x=srcRect.x; x<srcRect.x+srcRect.width; x++){
						boolean src = (srcdb.getElem(x+y*width)&0xFF000000)!=0;
						if(src && i==0){
							//1回目は輪郭部分を塗る
							boolean srcup = false;
							if((y-1)>=srcRect.y) srcup = (srcdb.getElem(x+(y-1)*width)&0xFF000000)!=0;
							boolean srcdown = false;
							if((y+1)<srcRect.y+srcRect.height) srcdown = (srcdb.getElem(x+(y+1)*width)&0xFF000000)!=0;
							boolean srcleft = false;
							if((x-1)>=srcRect.x) srcleft = (srcdb.getElem(x-1+y*width)&0xFF000000)!=0;
							boolean srcright = false;
							if((x+1)<srcRect.x+srcRect.width) srcright = (srcdb.getElem(x+1+y*width)&0xFF000000)!=0;
							
							if(!srcup&thickDown || !srcdown&thickUp ||
									!srcleft&thickRight || !srcright&thickLeft){
								int v = srcdb.getElem(x+y*width);
								int red = (v>>16)&0xFF;
								int green = (v>>8)&0xFF;
								int blue = (v>>0)&0xFF;
								float[] hsb = Color.RGBtoHSB(red, green, blue, null);
								hsb[2] -= (double)thickBright*(realThickWidth-i)/realThickWidth/20.0f;
								if(hsb[2]<0.0f) hsb[2] = 0.0f;
								Color col = Color.getHSBColor(hsb[0], hsb[1], hsb[2]);
								int c = (0xFF000000&v)+(col.getRed()<<16)+(col.getGreen()<<8)+(col.getBlue());
								newdb.setElem(x+y*width, c);
							}
						}
						else if(src){
							//2回目以降はすでに塗った部分のすぐ隣を順次塗っていく
							if((0xFF000000&newdb.getElem(x+y*width))==0){
								boolean dstup = false;
								if((y-1)>=srcRect.y) dstup = (newdb.getElem(x+(y-1)*width)&0xFF000000)!=0;
								boolean dstdown = false;
								if((y+1)<srcRect.y+srcRect.height) dstdown = (newdb.getElem(x+(y+1)*width)&0xFF000000)!=0;
								boolean dstleft = false;
								if((x-1)>=srcRect.x) dstleft = (newdb.getElem(x-1+y*width)&0xFF000000)!=0;
								boolean dstright = false;
								if((x+1)<srcRect.x+srcRect.width) dstright = (newdb.getElem(x+1+y*width)&0xFF000000)!=0;
								
								//幅    :←外側,内側→
								//width1:-10*thickBright
								//width3:-10*thickBright,-5*thickBright,-0
								
								if(dstup&thickDown || dstdown&thickUp ||
										dstleft&thickRight || dstright&thickLeft){
									newdb.setElem(x+y*width, 0x00adbeef);
								}
							}
						}
					}
				}
				for(int y=srcRect.y; y<srcRect.y+srcRect.height; y++){
					for(int x=srcRect.x; x<srcRect.x+srcRect.width; x++){
						if(newdb.getElem(x+y*width)==0x00adbeef){
							int v = srcdb.getElem(x+y*width);
							int red = (v>>16)&0xFF;
							int green = (v>>8)&0xFF;
							int blue = (v>>0)&0xFF;

							float[] hsb = Color.RGBtoHSB(red, green, blue, null);
							hsb[2] -= (double)thickBright*(realThickWidth-i)/realThickWidth/20.0f;
							if(hsb[2]<0.0f) hsb[2] = 0.0f;
							Color col = Color.getHSBColor(hsb[0], hsb[1], hsb[2]);
							int c = (0xFF000000&v)+(col.getRed()<<16)+(col.getGreen()<<8)+(col.getBlue());
							newdb.setElem(x+y*width, c);
						}
					}
				}
			}
		}*/
		
		/* ぼかしでどうにかできないか？
		if(useThick){
			//Thickness
			//輪郭に近い部分は暗く、離れたところは明るい
			
			//輪郭を取得
			DataBuffer newdb = newimg.getRaster().getDataBuffer();
			for(int y=srcRect.y; y<srcRect.y+srcRect.height; y++){
				for(int x=srcRect.x; x<srcRect.x+srcRect.width; x++){
					boolean src = (srcdb.getElem(x+y*width)&0xFF000000)!=0;
					if(src){
						//輪郭部分を塗る
						boolean srcup = false;
						if((y-1)>=srcRect.y) srcup = (srcdb.getElem(x+(y-1)*width)&0xFF000000)!=0;
						boolean srcdown = false;
						if((y+1)<srcRect.y+srcRect.height) srcdown = (srcdb.getElem(x+(y+1)*width)&0xFF000000)!=0;
						boolean srcleft = false;
						if((x-1)>=srcRect.x) srcleft = (srcdb.getElem(x-1+y*width)&0xFF000000)!=0;
						boolean srcright = false;
						if((x+1)<srcRect.x+srcRect.width) srcright = (srcdb.getElem(x+1+y*width)&0xFF000000)!=0;
						
						if(!srcup&thickDown || !srcdown&thickUp ||
								!srcleft&thickRight || !srcright&thickLeft){
							newdb.setElem(x+y*width, 0xFF000000);
						}
					}
				}
			}
			
			//ぼかし効果
			int realThickWidth = new int[]{1,2,3,4,5,7,10,15,20,30,50}[thickWidth];
			for(int i=0; i<realThickWidth/5; i++){
				//平滑化(濃いめ)
				final float[] operator={
						0.00f, 0.02f, 0.05f, 0.05f, 0.05f, 0.02f, 0.00f,
						0.02f, 0.05f, 0.05f, 0.07f, 0.05f, 0.05f, 0.02f,
						0.05f, 0.05f, 0.07f, 0.08f, 0.07f, 0.05f, 0.05f,
						0.05f, 0.07f, 0.08f, 0.10f, 0.08f, 0.07f, 0.05f,
						0.05f, 0.05f, 0.07f, 0.08f, 0.07f, 0.05f, 0.05f,
						0.02f, 0.05f, 0.05f, 0.07f, 0.05f, 0.05f, 0.02f,
						0.00f, 0.02f, 0.05f, 0.05f, 0.05f, 0.02f, 0.00f,
					};
				if(!thickUp){
					for(int y=0; y<2; y++){
						for(int x=0; x<7; x++){
							operator[7*y+x] = 0.0f;
						}
					}
				}
				if(!thickDown){
					for(int y=5; y<7; y++){
						for(int x=0; x<7; x++){
							operator[7*y+x] = 0.0f;
						}
					}
				}
				if(!thickLeft){
					for(int y=0; y<7; y++){
						for(int x=0; x<2; x++){
							operator[7*y+x] = 0.0f;
						}
					}
				}
				if(!thickRight){
					for(int y=0; y<7; y++){
						for(int x=5; x<7; x++){
							operator[7*y+x] = 0.0f;
						}
					}
				}
				Kernel blur=new Kernel(7,7,operator);
				ConvolveOp convop=new ConvolveOp(blur,ConvolveOp.EDGE_NO_OP,null);
				newimg=convop.filter(newimg,null);
			}
			for(int i=0; i<realThickWidth%5; i++){
				//平滑化(濃いめ)
				final float[] operator={
						0.04f, 0.06f, 0.04f,
						0.06f, 0.90f, 0.06f,
						0.04f, 0.06f, 0.04f
					};
				Kernel blur=new Kernel(3,3,operator);
				ConvolveOp convop=new ConvolveOp(blur,ConvolveOp.EDGE_NO_OP,null);
				newimg=convop.filter(newimg,null);
			}
			
			//内部シャドウを塗る
			newdb = newimg.getRaster().getDataBuffer();
			for(int y=srcRect.y-realThickWidth; y<srcRect.y+srcRect.height+realThickWidth; y++){
				for(int x=srcRect.x-realThickWidth; x<srcRect.x+srcRect.width+realThickWidth; x++){
					if(x<0 || y<0 ||x>=width||y>=height) continue;
					boolean src = (srcdb.getElem(x+y*width)&0xFF000000)!=0;
					if(src){
						int newc = newdb.getElem(x+y*width);
						if((0xFF000000&newc)==0){
							newdb.setElem(x+y*width, srcdb.getElem(x+y*width));
						}
						else{
							int v = srcdb.getElem(x+y*width);
							int red = (v>>16)&0xFF;
							int green = (v>>8)&0xFF;
							int blue = (v>>0)&0xFF;

							float[] hsb = Color.RGBtoHSB(red, green, blue, null);
							hsb[2] += (float)(thickBright-3.5f)*((newc>>24)&0xFF)/realThickWidth/300.0f;
							if(hsb[2]>1.0f) hsb[2] = 1.0f;
							else if(hsb[2]<0.0f) hsb[2] = 0.0f;
							Color col = Color.getHSBColor(hsb[0], hsb[1], hsb[2]);
							int c = (0xFF000000&v)+(col.getRed()<<16)+(col.getGreen()<<8)+(col.getBlue());
							newdb.setElem(x+y*width, c);
						}
					}
					else{
						newdb.setElem(x+y*width, 0x00000000);
					}
				}
			}
		}*/
		

		if(useThick){
			//Thickness
			//輪郭に近い部分は暗く、離れたところは明るい
			DataBuffer newdb = newimg.getRaster().getDataBuffer();
			
			int realThickWidth = new int[]{1,2,3,4,6,8,10,14,20,30,50}[thickWidth];
			for(int i=0; i<realThickWidth; i++){
				for(int y=srcRect.y; y<srcRect.y+srcRect.height; y++){
					for(int x=srcRect.x; x<srcRect.x+srcRect.width; x++){
						boolean src = (srcdb.getElem(x+y*width)&0xFF000000)!=0;
						if(src && i==0){
							//1回目は輪郭部分を塗る
							boolean srcup = false;
							if((y-1)>=srcRect.y) srcup = (srcdb.getElem(x+(y-1)*width)&0xFF000000)!=0;
							boolean srcdown = false;
							if((y+1)<srcRect.y+srcRect.height) srcdown = (srcdb.getElem(x+(y+1)*width)&0xFF000000)!=0;
							boolean srcleft = false;
							if((x-1)>=srcRect.x) srcleft = (srcdb.getElem(x-1+y*width)&0xFF000000)!=0;
							boolean srcright = false;
							if((x+1)<srcRect.x+srcRect.width) srcright = (srcdb.getElem(x+1+y*width)&0xFF000000)!=0;
							
							if(!srcup&thickDown || !srcdown&thickUp ||
									!srcleft&thickRight || !srcright&thickLeft){
								int v = srcdb.getElem(x+y*width);
								int red = (v>>16)&0xFF;
								int green = (v>>8)&0xFF;
								int blue = (v>>0)&0xFF;
								float[] hsb = Color.RGBtoHSB(red, green, blue, null);
								hsb[2] -= (double)thickBright*(realThickWidth-i)/realThickWidth/20.0f;
								if(hsb[2]<0.0f) hsb[2] = 0.0f;
								Color col = Color.getHSBColor(hsb[0], hsb[1], hsb[2]);
								int c = (0xFF000000&v)+(col.getRed()<<16)+(col.getGreen()<<8)+(col.getBlue());
								newdb.setElem(x+y*width, c);
							}
						}
						else if(src){
							//2回目以降はすでに塗った部分のすぐ隣を順次塗っていく
							if((0xFF000000&newdb.getElem(x+y*width))==0){
								boolean dstup = false;
								if((y-1)>=srcRect.y) dstup = (newdb.getElem(x+(y-1)*width)&0xFF000000)!=0;
								boolean dstdown = false;
								if((y+1)<srcRect.y+srcRect.height) dstdown = (newdb.getElem(x+(y+1)*width)&0xFF000000)!=0;
								boolean dstleft = false;
								if((x-1)>=srcRect.x) dstleft = (newdb.getElem(x-1+y*width)&0xFF000000)!=0;
								boolean dstright = false;
								if((x+1)<srcRect.x+srcRect.width) dstright = (newdb.getElem(x+1+y*width)&0xFF000000)!=0;

								//幅    :←外側,内側→
								//width1:-10*thickBright
								//width3:-10*thickBright,-5*thickBright,-0
								
								if(dstup&thickDown || dstdown&thickUp ||
										dstleft&thickRight || dstright&thickLeft){
									newdb.setElem(x+y*width, 0x00adbeef);
								}
								else if(i%3==0){
									//斜め方向の隣り合ったピクセルも調べる
									boolean dstul = false;
									if((y-1)>=srcRect.y && (x-1)>=srcRect.x) 
										dstul = (newdb.getElem(x-1+(y-1)*width)&0xFF000000)!=0;
									boolean dstur = false;
									if((y-1)>=srcRect.y && (x+1)<srcRect.x+srcRect.width) 
										dstur = (newdb.getElem(x+1+(y-1)*width)&0xFF000000)!=0;
									boolean dstdl = false;
									if((y+1)<srcRect.y+srcRect.height && (x-1)>=srcRect.x) 
										dstdl = (newdb.getElem(x-1+(y+1)*width)&0xFF000000)!=0;
									boolean dstdr = false;
									if((y+1)<srcRect.y+srcRect.height && (x+1)<srcRect.x+srcRect.width)
										dstdr = (newdb.getElem(x+1+(y+1)*width)&0xFF000000)!=0;
									
									if(dstul&(thickDown||thickRight) || dstur&(thickDown||thickLeft) ||
											dstdl&(thickUp||thickRight) || dstdr&(thickUp||thickLeft)){
										newdb.setElem(x+y*width, 0x00adbeef);
									}
								}
								
							}
						}
					}
				}
				for(int y=srcRect.y; y<srcRect.y+srcRect.height; y++){
					for(int x=srcRect.x; x<srcRect.x+srcRect.width; x++){
						if(newdb.getElem(x+y*width)==0x00adbeef){
							int v = srcdb.getElem(x+y*width);
							int red = (v>>16)&0xFF;
							int green = (v>>8)&0xFF;
							int blue = (v>>0)&0xFF;

							float[] hsb = Color.RGBtoHSB(red, green, blue, null);
							hsb[2] -= (double)thickBright*(realThickWidth-i)/realThickWidth/20.0f;
							hsb[1] += 2*(double)thickBright*(realThickWidth-i)/realThickWidth/20.0f;
							if(hsb[2]<0.0f) hsb[2] = 0.0f;
							if(hsb[1]>1.0f) hsb[1] = 1.0f;
							Color col = Color.getHSBColor(hsb[0], hsb[1], hsb[2]);
							int c = (0xFF000000&v)+(col.getRed()<<16)+(col.getGreen()<<8)+(col.getBlue());
							newdb.setElem(x+y*width, c);
						}
					}
				}
			}
		}

		//塗り残しを塗る
		DataBuffer newdb = newimg.getRaster().getDataBuffer();
		for(int y=srcRect.y; y<srcRect.y+srcRect.height; y++){
			for(int x=srcRect.x; x<srcRect.x+srcRect.width; x++){
				int v = srcdb.getElem(x+y*width);
				if((v&0xff000000)!=0){
					if((newdb.getElem(x+y*width)&0xFF000000)==0){
						newdb.setElem(x+y*width, v);
					}
				}
			}
		}
		
		if(useGrad){
			//Gradation
			//一方向への単純なグラデーション

			Point topPoint = null;
			Point bottomPoint = null;
			for(int y=srcRect.y; y<srcRect.y+srcRect.height; y++){
				for(int x=srcRect.x; x<srcRect.x+srcRect.width; x++){
					if((0xFF000000&srcdb.getElem(0, x+y*width))!=0){
						if(topPoint==null){
							topPoint = new Point(x,y);
							bottomPoint = new Point(x,y);
						}
						if(x*Math.sin(gradAngle)+y*Math.cos(gradAngle) < topPoint.x*Math.sin(gradAngle)+topPoint.y*Math.cos(gradAngle)){
							topPoint.x = x;
							topPoint.y = y;
						}
						if(x*Math.sin(gradAngle)+y*Math.cos(gradAngle) > bottomPoint.x*Math.sin(gradAngle)+bottomPoint.y*Math.cos(gradAngle)){
							bottomPoint.x = x;
							bottomPoint.y = y;
						}
					}
				}
			}

			newdb = newimg.getRaster().getDataBuffer();
			for(int y=srcRect.y; y<srcRect.y+srcRect.height; y++){
				for(int x=srcRect.x; x<srcRect.x+srcRect.width; x++){
					int newc = newdb.getElem(x+y*width);
					if((newc&0xFF000000)!=0){
						int c = 0;
						double percent;
						percent = (x*Math.sin(gradAngle)+y*Math.cos(gradAngle) - (topPoint.x*Math.sin(gradAngle)+topPoint.y*Math.cos(gradAngle)))
							/ (bottomPoint.x*Math.sin(gradAngle)+bottomPoint.y*Math.cos(gradAngle) - (topPoint.x*Math.sin(gradAngle)+topPoint.y*Math.cos(gradAngle)));
						percent=1.0-(1.0-percent)/(10-gradBright);
						if(percent>1.0) percent = 1.0;
						c = ((int)(((newc>>16)&0xFF)*percent+255*(1.0-percent)))<<16;
						c += ((int)(((newc>>8)&0xFF)*percent+255*(1.0-percent)))<<8;
						c += ((int)(((newc>>0)&0xFF)*percent+255*(1.0-percent)));
						newdb.setElem(0, x+y*width, 0xFF000000+c);
					}
				}
			}
		}
		
		//映り込みの上にてかりを重ねる
		if(reflStyle!=0) reflection(srcimg, newimg, reflStyle, reflBright, reflAngle*10, reflOffset);
		if(useHighlight) highlight(srcimg, newimg, highlBright, highlArea, highlOffset);
		
		//選択領域を新しくする
		owner.floating.replaceImage(newimg);
		owner.mainPane.repaint();
		
		if(cmd.equals("OK")){
			this.dispose();
			owner.mainPane.repaint();
			return;
		}
		
		this.getContentPane().setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));

	}
	
}


class PaintScaleDialog extends JDialog implements ActionListener {
	private static final long serialVersionUID = 1L;
	private PCARDFrame owner;
	private AffineTransform save_af;
	private JTextField widthfield;
	private JTextField heightfield;
	private JCheckBox keepRatio;
	
	PaintScaleDialog(PCARDFrame owner) {
		super(owner, true);
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		setModalExclusionType(ModalExclusionType.APPLICATION_EXCLUDE);
		this.owner = owner;
		save_af = owner.selectaf;
		getContentPane().setLayout(new BorderLayout());
		setTitle(PCARD.pc.intl.getDialogText("Scale Selection"));
		
		SetDialogContents();
		//the close box and Escape are Cancel: the preview's scaling stayed on the selection
		addWindowListener(new java.awt.event.WindowAdapter() {
			@Override public void windowClosing(java.awt.event.WindowEvent e) { cancel(); }
		});
		
		DialogPlace.center(this, owner, 200, 200, -20);
		
		setResizable(false);
		setVisible(true);
	}

	private void cancel(){
		owner.selectaf = save_af;
		dispose();
		owner.mainPane.repaint();
	}

	/** A size the selection can be made (99999 × 99999 has no room in the memory) */
	static boolean usable(long width, long height){
		return width>0 && height>0 && width*height <= 16_000_000L;
	}
	/** The number in the field, 0 when it holds none or too long a one */
	private static int number(JTextField field){
		String s = field.getText().trim();
		return s.matches("[0-9]{1,6}") ? Integer.parseInt(s) : 0;
	}

	private void SetDialogContents()
	{
		this.getContentPane().removeAll();
		
		JPanel mainpanel = new JPanel();
		mainpanel.setLayout(new GridLayout(3,1));
		getContentPane().add("Center", mainpanel);

		Rectangle rect = owner.floating.bounds();
		
		{
			JPanel panel = new JPanel();
			mainpanel.add(panel);
			
			JLabel label = new JLabel(PCARD.pc.intl.getDialogText("Width:"));
			label.setPreferredSize(new Dimension(64, label.getPreferredSize().height));
			panel.add(label);
			
			widthfield = new JTextField(""+rect.width);
			widthfield.setName("width");
			widthfield.setPreferredSize(new Dimension(64, widthfield.getPreferredSize().height));
			widthfield.getDocument().addDocumentListener(new DocListener(widthfield));
			panel.add(widthfield);
		}
		{
			JPanel panel = new JPanel();
			mainpanel.add(panel);
			
			JLabel label = new JLabel(PCARD.pc.intl.getDialogText("Height:"));
			label.setPreferredSize(new Dimension(64, label.getPreferredSize().height));
			panel.add(label);
			
			heightfield = new JTextField(""+rect.height);
			heightfield.setName("height");
			heightfield.setPreferredSize(new Dimension(64, heightfield.getPreferredSize().height));
			heightfield.getDocument().addDocumentListener(new DocListener(heightfield));
			panel.add(heightfield);
		}
		{
			keepRatio = new JCheckBox(PCARD.pc.intl.getDialogText("Keep aspect ratio"));
			keepRatio.setName("Keep aspect ratio");
			keepRatio.setSelected(true);
			mainpanel.add(keepRatio);
		}

		JPanel okpanel = new JPanel();
		getContentPane().add("South", okpanel);
		
		//ok, cancel
		{
			JButton button = new JButton(PCARD.pc.intl.getDialogText("Cancel"));
			button.setName("Cancel");
			button.addActionListener(this);
			okpanel.add(button);
			DialogPlace.escape(this, button);
		}
		{
			JButton button = new JButton(PCARD.pc.intl.getDialogText("OK"));
			button.setName("OK");
			button.addActionListener(this);
			okpanel.add(button);
		}
		
		this.getContentPane().repaint();
		//this.setVisible(true);
	}

	static boolean flag = false;
	
	class DocListener implements DocumentListener
	{
		JTextField jfield;
		
		public DocListener(JTextField fld){
			jfield = fld;
		}
		
		public void changedUpdate(DocumentEvent e) {
			if(owner.floating==null) return;
			Rectangle rect = owner.floating.bounds();

			if(flag) return;
			int newwidth = number(widthfield), newheight = number(heightfield);
			if((jfield==widthfield ? newwidth : newheight)==0) return;

			flag = true;
			
			if(jfield.getName().equals("width")){
				if(keepRatio.isSelected()){
					heightfield.setText(""+Math.max(1, (long)newwidth*rect.height/rect.width));
				}
			}
			else if(jfield.getName().equals("height")){
				if(keepRatio.isSelected()){
					widthfield.setText(""+Math.max(1, (long)newheight*rect.width/rect.height));
				}
			}
			
			flag = false;

			newwidth = number(widthfield);
			newheight = number(heightfield);
			if(!usable(newwidth, newheight)) return;
			
			double xrate, yrate;
			if(keepRatio.isSelected()){
				if(newwidth>newheight){
					xrate = (double)newwidth/rect.width;
					yrate = xrate;
				}else{
					yrate = (double)newheight/rect.height;
					xrate = yrate;
				}
			}
			else{
				xrate = (double)newwidth/rect.width;
				yrate = (double)newheight/rect.height;
			}


		    AffineTransform af = new AffineTransform();
		    af.scale(xrate, yrate);
			Rectangle moverect = owner.floating.bounds();
		    af.translate(moverect.x/xrate-moverect.x, moverect.y/yrate-moverect.y);
			owner.selectaf = af;
			owner.mainPane.repaint();
		}

		public void insertUpdate(DocumentEvent e) {
			changedUpdate(e);
		}

		public void removeUpdate(DocumentEvent e) {
			changedUpdate(e);
		}
	}
	
	@Override
	public void actionPerformed(ActionEvent e) {
		String name = ((JComponent)e.getSource()).getName();
		String cmd = name; //(the parts' names are not translated)

		if(cmd==null) return;
		
		if(cmd.equals("Cancel")){
			cancel();
			return;
		}
		else if(cmd.equals("OK")){
			//拡大縮小を反映
			int newwidth = number(widthfield), newheight = number(heightfield);
			if(!usable(newwidth, newheight)){
				new GDialog(owner, PCARD.pc.intl.getDialogText("Illegal size."), null, "OK", null, null);
				return; //(what was typed stays, to be put right)
			}
			
			if(owner.floating!=null){
				GMenuPaint.setUndo();
				owner.floating.scaleTo(newwidth, newheight);
			}

			owner.selectaf = save_af;
			this.dispose();
			owner.mainPane.repaint();
			return;
		}
	}
}


class PaintBlendDialog extends JDialog implements ActionListener {
	private static final long serialVersionUID = 1L;
	private PCARDFrame owner;
	static PaintBlendDialog dialog;

	static void showPaintBlendDialog(PCARDFrame owner) {
		if(dialog!=null && dialog.owner == owner){
			dialog.SetDialogContents();
			DialogPlace.top(dialog, owner, 300, 150);
			dialog.setVisible(true);
			return;
		}
		
		if(dialog!=null){
			dialog.dispose();
		}
		
		dialog = new PaintBlendDialog(owner);
	}
	
	private PaintBlendDialog(PCARDFrame owner) {
		super(owner, false);
		this.owner = owner;
		getContentPane().setLayout(new BorderLayout());
		setTitle(PCARD.pc.intl.getDialogText("Blending Mode"));
		
		SetDialogContents();
		
		DialogPlace.top(this, owner, 300, 150);
		
		setResizable(false);
		setVisible(true);
	}

	private void SetDialogContents()
	{
		this.getContentPane().removeAll();
		
		JPanel mainpanel = new JPanel();
		getContentPane().add("Center", mainpanel);

		{
			JPanel aqpanel = new JPanel();
			Border aquaBorder = UIManager.getBorder("TitledBorder.aquaVariant");
			if(aquaBorder==null){
				aquaBorder = new EtchedBorder();
			}
			aqpanel.setBorder( aquaBorder );
			getContentPane().add("Center", aqpanel);

			JPanel panel = new JPanel();
			panel.setOpaque(false);
			aqpanel.add(panel);
			
			String[] value = new String[]{
					PCARD.pc.intl.getDialogText("Copy"),
					PCARD.pc.intl.getDialogText("Blend"), //指定の強さでアルファブレンド
					PCARD.pc.intl.getDialogText("Add"), //(指定の強さで加算)発光
					PCARD.pc.intl.getDialogText("Subtract"), //(指定の強さで減算)焼きこみ
					PCARD.pc.intl.getDialogText("Multiply"), //乗算
					PCARD.pc.intl.getDialogText("Screen"), //指定の輝度から引いた色で掛け算
					PCARD.pc.intl.getDialogText("Darken"), //暗い色を残す
					PCARD.pc.intl.getDialogText("Lighten"), //明るい色を残す
					PCARD.pc.intl.getDialogText("Difference"), //差の絶対値
					PCARD.pc.intl.getDialogText("Hue"), //色相
					PCARD.pc.intl.getDialogText("Color"), //色相と彩度
					PCARD.pc.intl.getDialogText("Saturation"), //彩度
					PCARD.pc.intl.getDialogText("Luminosity"), //輝度
					PCARD.pc.intl.getDialogText("Alpha Channel") //輝度をアルファチャンネルに
				};
			JComboBox<String> combo = new JComboBox<>(value);
			combo.setName("Mode");
			combo.setSelectedIndex(owner.blendMode);
			combo.setMaximumRowCount(32);
			combo.addActionListener(this);
			panel.add(combo);
			
			panel = new JPanel();
			panel.setOpaque(false);
			aqpanel.add(panel);
			
			value = new String[21];
			for(int i=0; i<value.length; i++){
				value[i] = i*5+"%";
			}
			combo = new JComboBox<>(value);
			combo.setName("Level");
			combo.setSelectedIndex(owner.blendLevel/5);
			combo.setMaximumRowCount(32);
			combo.addActionListener(this);
			panel.add(combo);
		}
		
		this.getContentPane().repaint();
	}
	
	@Override
	public void actionPerformed(ActionEvent e) {
		String name = ((JComponent)e.getSource()).getName();
		String cmd = name; //(the parts' names are not translated)

		if(cmd==null) return;
		
		if(cmd!=null && cmd.equals("Mode")){
			//the pop-up is in the modes' order (MyPanel.blendMode). By its text, two modes that are one word in a language were one
			owner.blendMode = ((JComboBox)e.getSource()).getSelectedIndex();
		}
		if(cmd!=null && cmd.equals("Level")){
			int index = ((JComboBox)e.getSource()).getSelectedIndex();
			owner.blendLevel = index*5;
		}
		
		owner.mainPane.repaint();
	}
}