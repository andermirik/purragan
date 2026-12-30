package dev.univ.nyanplay;

import java.io.File;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.attribute.BasicFileAttributes;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

/** Runs in app_process. Only the decision leaves this process. */
public final class StockPreference {
    static final String PACKAGE="com.iflytek.autofly.mediagroup";
    static final String HEADER="NYAN_STOCK_SOURCE";
    static final String YES="{\"bluetooth\":true}";

    public static void main(String[] args) {
        boolean bt=false;
        if(args.length==1)try {
            // Android can alias /data/user/0 to /data/data. Resolve the package
            // directory, then disallow links below it.
            File dir=new File(args[0]).getCanonicalFile();
            bt=PACKAGE.equals(dir.getName()) && bluetooth(new File(dir,"shared_prefs/sp_player_type.xml"));
        } catch(Exception unavailable){ /* Do not print paths or preferences. */ }
        System.out.println(HEADER+" "+(bt?YES:"{\"bluetooth\":false}"));
    }

    static boolean bluetooth(File file) {
        try {
            Path path=file.toPath(),backup=path.resolveSibling(file.getName()+".bak");
            // SharedPreferences can roll back to the backup on the next load.
            if(!file.getCanonicalFile().equals(file.getAbsoluteFile())
                    || !Files.notExists(backup,LinkOption.NOFOLLOW_LINKS))return false;
            BasicFileAttributes before=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(!before.isRegularFile() || before.size()==0 || before.size()>65536)return false;
            ByteBuffer data=ByteBuffer.allocate((int)before.size()+1);
            try(SeekableByteChannel input=Files.newByteChannel(path,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
                while(data.hasRemaining() && input.read(data)>0){}
            }
            if(data.position()!=before.size())return false;
            data.flip();
            String xml=StandardCharsets.UTF_8.newDecoder().decode(data).toString();
            // The platform writes UTF-8 map XML without DTDs or entities.
            if(xml.contains("<!") || xml.indexOf(0)>=0)return false;
            DocumentBuilder parser=DocumentBuilderFactory.newInstance().newDocumentBuilder();
            parser.setErrorHandler(new DefaultHandler());
            Element map=parser.parse(new InputSource(new StringReader(xml))).getDocumentElement();
            if(!"map".equals(map.getNodeName()))return false;
            // MediaGroup 8.3 stores source and optionally audio_focus. Validate
            // the entire record, without using the focus value to permit play.
            boolean found=false,focus=false;
            for(Node node=map.getFirstChild();node!=null;node=node.getNextSibling()){
                if(node.getNodeType()==Node.TEXT_NODE && node.getNodeValue().trim().isEmpty())continue;
                if(!(node instanceof Element))return false;
                Element entry=(Element)node;
                String key=entry.getAttribute("name");
                if("audio_focus".equals(key)){
                    if(focus || !"int".equals(entry.getTagName()) || entry.hasChildNodes())return false;
                    Integer.parseInt(entry.getAttribute("value"));
                    focus=true;
                    continue;
                }
                if(!"source".equals(key))return false;
                if(found || !"string".equals(entry.getTagName()) || entry.getChildNodes().getLength()!=1
                        || entry.getFirstChild().getNodeType()!=Node.TEXT_NODE
                        || !"BT_MUSIC".equals(entry.getFirstChild().getNodeValue()))return false;
                found=true;
            }
            BasicFileAttributes after=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            return found && before.fileKey()!=null && before.fileKey().equals(after.fileKey())
                    && before.size()==after.size()
                    && before.lastModifiedTime().equals(after.lastModifiedTime())
                    && Files.notExists(backup,LinkOption.NOFOLLOW_LINKS);
        } catch(Exception unavailable){return false;}
    }
}
