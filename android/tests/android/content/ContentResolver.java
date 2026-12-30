package android.content;
public class ContentResolver {
 public java.io.ByteArrayOutputStream data=new java.io.ByteArrayOutputStream();
 public java.io.OutputStream openOutputStream(android.net.Uri uri,String mode) throws java.io.FileNotFoundException {data.reset();return data;}
}
