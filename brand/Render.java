import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Base64;
import javax.imageio.ImageIO;

// Render the selected application artwork into CarPlay's OEM icon resources.
class Render {
    public static void main(String[] args) throws Exception {
        Path source=Path.of(args.length==0?"brand/purragan.png":args[0]);
        BufferedImage original=ImageIO.read(source.toFile());
        if(original==null)throw new IllegalArgumentException("Cannot decode brand artwork");
        for(int size:new int[]{120,180,256,384}) {
            BufferedImage image=original;
            // Progressive reduction keeps the grille and diagonal edges smooth.
            while(image.getWidth()>size*2 && image.getHeight()>size*2)
                image=resize(image,Math.max(size,image.getWidth()/2),Math.max(size,image.getHeight()/2));
            image=resize(image,size,size);
            Path png=Path.of("brand/nyan-"+size+".png");
            var bytes=new ByteArrayOutputStream();
            ImageIO.write(image,"png",bytes);
            if(size==384){
                write(Path.of("nyanplay/res/drawable-nodpi/purragan_launcher.png"),bytes.toByteArray());
                write(Path.of("nyanplay/res/mipmap-xxxhdpi/ic_launcher.png"),bytes.toByteArray());
                continue;
            }
            write(png,bytes.toByteArray());
            Path encoded=Path.of("LIVI-main/native/crates/livi-core-proto/res/icon-"+size+".b64");
            write(encoded,(Base64.getEncoder().encodeToString(bytes.toByteArray())+"\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }
    }
    private static void write(Path path,byte[] content) throws Exception {
        if(!Files.exists(path) || !Arrays.equals(Files.readAllBytes(path),content))Files.write(path,content);
    }
    private static BufferedImage resize(BufferedImage source,int width,int height) {
        BufferedImage target=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g=target.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
        double ratio=Math.min(width/(double)source.getWidth(),height/(double)source.getHeight());
        int w=(int)Math.round(source.getWidth()*ratio),h=(int)Math.round(source.getHeight()*ratio);
        g.setColor(new Color(source.getRGB(0,0),true));
        g.fillRect(0,0,width,height);
        g.drawImage(source,(width-w)/2,(height-h)/2,w,h,null);
        g.dispose();
        return target;
    }
}
