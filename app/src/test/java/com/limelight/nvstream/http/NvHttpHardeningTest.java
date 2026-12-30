package com.limelight.nvstream.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.xmlpull.v1.XmlPullParserException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Arrays;

import okhttp3.MediaType;
import okhttp3.ResponseBody;

// NOTE: Covers the host reply hardening ported from moonlight-stream/moonlight-android.
@RunWith(RobolectricTestRunner.class)
public class NvHttpHardeningTest {
    private static final String INFO = "<root status_code=\"200\"><hostname>PC</hostname><uniqueid>abc</uniqueid>"
            + "<PairStatus>1</PairStatus><HttpsPort>47984</HttpsPort><state>SUNSHINE_SERVER_FREE</state></root>";

    private ServerSocket server;

    @After
    public void stopServer() throws IOException {
        if (server != null) {
            server.close();
        }
    }

    private NvHTTP hostAnswering(int status, String body) throws IOException {
        server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        ServerSocket listening = server;
        Thread host = new Thread(() -> {
            while (!listening.isClosed()) {
                try (Socket client = listening.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                    String line = in.readLine();
                    while (line != null && !line.isEmpty()) {
                        line = in.readLine();
                    }
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    String location = status == 302 ? "Location: http://127.0.0.1:1/elsewhere\r\n" : "";
                    OutputStream out = client.getOutputStream();
                    out.write(("HTTP/1.1 " + status + " X\r\n" + location + "Content-Length: " + bytes.length
                            + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    out.write(bytes);
                    out.flush();
                } catch (IOException ignored) {
                    // The test closed the socket.
                }
            }
        });
        host.setDaemon(true);
        host.start();

        return new NvHTTP(new ComputerDetails.AddressTuple("127.0.0.1", server.getLocalPort()),
                0, "0123456789ABCDEF", null, new LimelightCryptoProvider() {
            @Override
            public X509Certificate getClientCertificate() {
                return null;
            }

            @Override
            public PrivateKey getClientPrivateKey() {
                return null;
            }

            @Override
            public byte[] getPemEncodedClientCertificate() {
                return new byte[0];
            }

            @Override
            public String encodeBase64String(byte[] data) {
                return "";
            }
        });
    }

    @Test
    public void aRedirectIsNotFollowed() throws IOException {
        NvHTTP http = hostAnswering(302, "");
        HostHttpResponseException e = assertThrows(HostHttpResponseException.class, () -> http.getServerInfo(true));
        assertEquals(302, e.getErrorCode());
    }

    @Test
    public void aPlainHttpAnswerNeverCountsAsPaired() throws Exception {
        NvHTTP http = hostAnswering(200, INFO);
        assertEquals(PairingManager.PairState.NOT_PAIRED, http.getPairState());
        assertEquals(PairingManager.PairState.NOT_PAIRED, http.getComputerDetails(true).pairState);
    }

    @Test
    public void anOversizedReplyIsRefused() throws IOException {
        MediaType type = MediaType.parse("text/xml");
        ResponseBody small = ResponseBody.create(new byte[1024], type);
        assertEquals(1024, NvHTTP.readBoundedString(small).length());
        ResponseBody big = ResponseBody.create(new byte[NvHTTP.MAX_HTTP_RESPONSE_BYTES + 1], type);
        assertThrows(IOException.class, () -> NvHTTP.readBoundedString(big));
    }

    @Test
    public void aServerInfoOverItsSmallerCapIsRefused() throws IOException {
        char[] padding = new char[NvHTTP.MAX_SERVERINFO_RESPONSE_BYTES];
        Arrays.fill(padding, 'a');
        NvHTTP http = hostAnswering(200, "<root status_code=\"200\"><x>" + new String(padding) + "</x></root>");
        assertThrows(IOException.class, () -> http.getServerInfo(true));
    }

    @Test
    public void badNumbersRaiseAParserError() throws IOException {
        NvHTTP http = hostAnswering(200, INFO);
        String xml = "<root status_code=\"200\"><state>X_SERVER_BUSY</state><currentgame>one</currentgame>"
                + "<ServerCodecModeSupport>x</ServerCodecModeSupport></root>";
        assertThrows(XmlPullParserException.class, () -> http.getCurrentGame(xml));
        assertThrows(XmlPullParserException.class, () -> http.getServerCodecModeSupport(xml));
    }

    @Test
    public void aBlankHostNameReadsAsUnknown() throws Exception {
        NvHTTP http = hostAnswering(200, INFO.replace(">PC<", ">   <"));
        assertEquals("UNKNOWN", http.getComputerDetails(true).name);
    }

    @Test
    public void wellFormedRepliesAreRead() throws Exception {
        assertEquals("PC", NvHTTP.getXmlString(INFO, "hostname", true));
        assertNull(NvHTTP.getXmlString(INFO, "mac", false));
        assertEquals(2, NvHTTP.getXmlArray("<root status_code=\"200\"><c>a</c><c>b</c></root>", "c", true).size());
    }

    @Test
    public void malformedRepliesRaiseAParserError() {
        StringBuilder deep = new StringBuilder("<root status_code=\"200\">");
        for (int i = 0; i < 100; i++) {
            deep.append("<a>");
        }
        String[] bad = {
                "",
                "<other status_code=\"200\"><x>1</x></other>",
                "<root status_code=\"200\"><x>1</x>",
                "<root><x>1</x></root>",
                "<root status_code=\"abc\"><x>1</x></root>",
                deep.toString(),
        };
        for (String xml : bad) {
            assertThrows(xml, XmlPullParserException.class, () -> NvHTTP.getXmlString(xml, "x", false));
        }
    }

    @Test
    public void aBrokenAppListRaisesAParserError() {
        String[] bad = {
                "<root status_code=\"200\"> x </root>",
                "<root status_code=\"200\"><App><IDX>first</IDX></App></root>",
        };
        for (String xml : bad) {
            assertThrows(xml, XmlPullParserException.class, () -> NvHTTP.getAppListByReader(new StringReader(xml)));
        }
    }

    @Test
    public void onlyIpLiteralsBecomeHostAddresses() {
        assertEquals("192.0.2.20", NvHTTP.parseHostIpLiteral("192.0.2.20"));
        assertEquals("198.51.100.30", NvHTTP.parseHostIpLiteral("198.51.100.30"));
        assertEquals("2001:db8:0:0:0:0:0:1", NvHTTP.parseHostIpLiteral("2001:db8::1"));
        String[] refused = {null, "", "example.com", "1.2.3", "127.0.0.1", "0.0.0.0", "224.0.0.1", // public-scan: allow
                "255.255.255.255", "fe80::1%eth0", "[::1]", "::1", "999.1.1.1"};
        for (String value : refused) {
            assertNull(value, NvHTTP.parseHostIpLiteral(value));
        }
    }

    @Test
    public void portsOutsideTheValidRangeAreReplaced() throws Exception {
        NvHTTP http = hostAnswering(200, INFO);
        String bad = "<root status_code=\"200\"><HttpsPort>70000</HttpsPort><ExternalPort>x</ExternalPort></root>";
        assertEquals(47984, http.getHttpsPort(bad));
        assertEquals(server.getLocalPort(), http.getExternalPort(bad));
        assertThrows(IllegalArgumentException.class, () -> new ComputerDetails.AddressTuple("192.0.2.2", 70000));
    }
}
