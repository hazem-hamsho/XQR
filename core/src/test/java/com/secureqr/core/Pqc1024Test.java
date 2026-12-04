package com.secureqr.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.List;
import javax.crypto.AEADBadTagException;
public class Pqc1024Test {
 @Test public void sameInstitutionMasterSupportsBothProfilesAndAutomaticReading() throws Exception {
  var keys=PqcQr.generateRecipientKeys(); char[] pass="Synthetic-profile-2026!".toCharArray();
  String public1024=PqcQr1024.publicKeyCode(keys.privateKeyBytes());
  assertEquals(2509,public1024.length());
  String code=PqcQr1024.encryptExpiring("new profile",SecureQr.ContentType.TEXT,pass,public1024,System.currentTimeMillis()+60000);
  assertEquals(3226,code.length()); assertTrue(PqcQr.isCandidate(code));
  assertEquals("new profile",PqcQr.decryptAny(code,pass,List.of(keys.privateKeyBytes())).decoded().getText());
  assertEquals("new profile",PqcQr.decrypt(code,pass,keys.privateKeyBytes()).getText());
  assertThrows(AEADBadTagException.class,()->PqcQr.decrypt(code,"wrong".toCharArray(),keys.privateKeyBytes()));
  String old=PqcQr.encrypt("old profile",SecureQr.ContentType.TEXT,pass,keys.publicKeyCode());
  assertEquals("old profile",PqcQr.decrypt(old,pass,keys.privateKeyBytes()).getText());
  boolean[][] qr=QrSymbol.encodeForLabel(code); assertTrue(qr.length<=185);
  int side=qr.length*4; int[] pixels=new int[side*side];
  for(int y=0;y<side;y++)for(int x=0;x<side;x++)pixels[y*side+x]=qr[y/4][x/4]?0xff000000:0xffffffff;
  assertEquals(code,QrSymbol.decodePixels(pixels,side,side));
  assertTrue(QrSymbol.encode(code).length<=185);
 }
}
