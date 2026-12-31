package cn.qaiu.pocketdrive;
public final class SendTest {
    public static void main(String[] args)throws Exception{
        String[] fields=args[0].split(":");
        Pairing.send("test-only-ticket",fields[2],Pairing.hex(fields[3]));
    }
}
