package cn.qaiu.pocketdrive;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Local text-only preview of Open XML and OpenDocument packages. */
final class Office extends DefaultHandler {
    final StringBuilder out=new StringBuilder("文字预览 · 不含原始排版和图片\n\n");
    final ArrayList<String> strings=new ArrayList<>();
    StringBuilder shared;
    boolean index;
    StringBuilder value;
    int left=16*1024*1024, chars=1000000;
    static String read(File file)throws Exception{
        Office reader=new Office();
        SAXParserFactory f=SAXParserFactory.newInstance();
        f.setNamespaceAware(true);
        SAXParser parser=f.newSAXParser();
        try(ZipFile zip=new ZipFile(file)){
            List<ZipEntry> files=new ArrayList<>();
            Enumeration<? extends ZipEntry> entries=zip.entries();
            while(entries.hasMoreElements()){
                ZipEntry e=entries.nextElement();
                if(e.getName().matches("word/document[.]xml|content[.]xml|ppt/slides/slide[0-9]+[.]xml|xl/sharedStrings[.]xml|xl/worksheets/sheet[0-9]+[.]xml"))files.add(e);
                if(files.size()>500)throw new IOException();
            }
            if(files.isEmpty())throw new IOException();
            files.sort(Comparator.comparingInt(a->{
                String n=a.getName().replaceAll("[^0-9]","");
                return n.isEmpty()?0:Integer.parseInt(n);
            }));
            for(ZipEntry entry:files){
                if(entry.getSize()<0||entry.getSize()>reader.left)throw new IOException();
                reader.left-=entry.getSize();
                String name=entry.getName();
                reader.odf=name.equals("content.xml");
                if(name.startsWith("ppt/")||name.startsWith("xl/worksheets/"))
                    reader.out.append("\n").append(name.startsWith("ppt/")?"幻灯片 ":"工作表 ").append(name.replaceAll("[^0-9]","")).append("\n\n");
                try(InputStream input=zip.getInputStream(entry)){
                    byte[] bytes=new byte[(int)entry.getSize()];
                    new DataInputStream(input).readFully(bytes);
                    String xml=new String(bytes,"UTF-8");
                    if(xml.contains("<!DOCTYPE")||xml.contains("<!ENTITY")||xml.indexOf(0)>=0)throw new IOException();
                    parser.parse(new InputSource(new StringReader(xml)),reader);
                }
            }
        }
        return reader.out.toString();
    }
    public void startElement(String ns,String local,String q,Attributes attrs){
        if(out.length()>1000000)throw new IllegalArgumentException();
        if(local.equals("si"))shared=new StringBuilder();
        if(local.equals("c"))index="s".equals(attrs.getValue("t"));
        if(local.equals("v")||local.equals("t"))value=new StringBuilder();
    }
    public void characters(char[] data,int off,int n)throws SAXException{
        if((chars-=n)<0)throw new SAXException("size");
        if(value!=null)value.append(data,off,n);
        else if(odf)out.append(data,off,n);
    }
    boolean odf;
    public void endElement(String ns,String local,String q){
        if(value!=null&&(local.equals("t")||local.equals("v"))){
            if(shared!=null)shared.append(value);
            else if(index&&local.equals("v"))out.append(strings.get(Integer.parseInt(value.toString())));
            else out.append(value);
            value=null;
        }
        if(local.equals("si")&&shared!=null){strings.add(shared.toString());shared=null;}
        if(local.equals("p")||local.equals("row")||local.equals("table-row"))out.append('\n');
        if(local.equals("c")||local.equals("tab")||local.equals("table-cell"))out.append('\t');
    }
}
