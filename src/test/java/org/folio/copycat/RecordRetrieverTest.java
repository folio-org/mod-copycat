package org.folio.copycat;

import org.folio.okapi.testing.UtilityClassTester;
import org.folio.rest.jaxrs.model.CopyCatProfile;
import org.folio.rest.jaxrs.model.TargetOptions;
import org.junit.jupiter.api.Test;
import org.yaz4j.Connection;
import org.yaz4j.exception.Bib1Exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class RecordRetrieverTest {
  private static final String URL_ZTEST = TestServer.zurl();
  private static final String URL_BAD_TARGET = "127.0.0.1:" + TestServer.closedPort() + "/Default";
  private static final String ONE_HIT = "1";

  @Test
  void constructor() {
    UtilityClassTester.assertUtilityClass(RecordRetriever.class);
  }


  @Test
  void getJsonMarcOK() {
    CopyCatProfile copyCatProfile = new CopyCatProfile()
        .withName("yaz-ztest")
        .withUrl(URL_ZTEST)
        .withExternalIdQueryMap("$identifier")
        .withTargetOptions(new TargetOptions()
            .withAdditionalProperty("preferredRecordSyntax", "usmarc"));

    var rec = RecordRetriever.getRecordAsJsonObject(copyCatProfile, ONE_HIT);
    assertThat(rec.getJsonArray("fields").getJsonObject(3)
        .getString("008")).startsWith("910710");
  }

  @Test
  void getJsonMarcOKMarcEncoding() {
    CopyCatProfile copyCatProfile = new CopyCatProfile()
        .withName("yaz-ztest")
        .withUrl(URL_ZTEST)
        .withExternalIdQueryMap("$identifier")
        .withTargetOptions(new TargetOptions()
            .withAdditionalProperty("preferredRecordSyntax", "usmarc")
            .withAdditionalProperty(RecordRetriever.MARCENCODING_PROPERTY, "iso-8859-1"));

    var rec = RecordRetriever.getRecordAsJsonObject(copyCatProfile, ONE_HIT);
    assertThat(rec.getJsonArray("fields").getJsonObject(3)
        .getString("008")).startsWith("910710");
  }

  @Test
  void getJsonMarcMarcEncodingNumeric() {
    CopyCatProfile copyCatProfile = new CopyCatProfile()
        .withName("yaz-ztest")
        .withUrl(URL_ZTEST)
        .withExternalIdQueryMap("$identifier")
        .withTargetOptions(new TargetOptions()
            .withAdditionalProperty(RecordRetriever.MARCENCODING_PROPERTY, 865));

    var rec = RecordRetriever.getRecordAsJsonObject(copyCatProfile, ONE_HIT);
    assertThat(rec.getJsonArray("fields").getJsonObject(3)
        .getString("008")).startsWith("910710");
  }

  @Test
  void getLineMarcOK() {
    CopyCatProfile copyCatProfile = new CopyCatProfile()
        .withName("yaz-ztest")
        .withUrl(URL_ZTEST)
        .withExternalIdQueryMap("$identifier");

    var rec = RecordRetriever.getRecordAsBytes(copyCatProfile, ONE_HIT, "render");
    String line = new String(rec);
    assertThat(line).contains("245 10 $a How to program a computer");
  }

  @Test
  void getSutrsOK() {
    CopyCatProfile copyCatProfile = new CopyCatProfile()
        .withName("yaz-ztest")
        .withUrl(URL_ZTEST)
        .withExternalIdQueryMap("$identifier")
        .withTargetOptions(new TargetOptions()
            .withAdditionalProperty("preferredRecordSyntax", "sutrs")
            .withAdditionalProperty("timeout", 10));

    var rec = RecordRetriever.getRecordAsBytes(copyCatProfile, ONE_HIT, "render");
    String sutrs = new String(rec);
    assertThat(sutrs).isEqualTo("This is dummy SUTRS record number 1\n");
  }

  @Test
  void getBadOption() {
    CopyCatProfile copyCatProfile = new CopyCatProfile()
        .withName("yaz-ztest")
        .withUrl(URL_ZTEST)
        .withExternalIdQueryMap("$identifier")
        .withTargetOptions(new TargetOptions()
            .withAdditionalProperty("structure", Boolean.TRUE));

    Exception exception = assertThrows(RecordRetrieverException.class, () -> {
      RecordRetriever.getRecordAsBytes(copyCatProfile, ONE_HIT, "render");
    });
    assertThat(exception.getMessage()).isEqualTo("Illegal options type for key structure: class java.lang.Boolean");
  }

  @Test
  void getMarcUnknownDatabase() {
    CopyCatProfile copyCatProfile = new CopyCatProfile()
      .withName("yaz-ztest")
      .withUrl(TestServer.hostPort() + "/unknown")
      .withExternalIdQueryMap("$identifier");

    Exception exception = assertThrows(RecordRetrieverException.class, () -> {
      RecordRetriever.getRecordAsBytes(copyCatProfile, ONE_HIT, "json");
    });
    assertThat(exception.getMessage())
        .startsWith("Z39.50 error: server " + copyCatProfile.getUrl() + " returned diagnostic: ")
        .endsWith(". Perhaps the copycat profile is incorrectly configured for this server");
    assertThat(exception.getCause()).isInstanceOf(Bib1Exception.class);
    var diagnostic = (Bib1Exception) exception.getCause();
    assertThat(diagnostic.getCode()).isEqualTo(109);
    assertThat(diagnostic.getDiagnosticSet()).isEqualTo("Bib-1");
  }

  @Test
  void getMarcBadTarget() {
    CopyCatProfile copyCatProfile = new CopyCatProfile()
        .withName("yaz-ztest")
        .withUrl(URL_BAD_TARGET)
        .withExternalIdQueryMap("$identifier")
        .withTargetOptions(new TargetOptions()
            .withAdditionalProperty("timeout", 1)); // low timeout so we it's not taking too long

    Exception exception = assertThrows(RecordRetrieverException.class, () -> {
      RecordRetriever.getRecordAsBytes(copyCatProfile, ONE_HIT, "json");
    });
    assertThat(exception.getMessage())
      .contains("Z39.50 error: ");
  }

  @Test
  void getMarcInitRejected() {
    CopyCatProfile copyCatProfile = new CopyCatProfile()
        .withName("rejected init")
        .withAuthentication("foo bar")
        .withUrl(TestServer.rejectedUrl())
        .withExternalIdQueryMap("@attr 1=1211 $identifier");

    Exception exception = assertThrows(RecordRetrieverException.class, () -> {
      RecordRetriever.getRecordAsBytes(copyCatProfile, ONE_HIT, "json");
    });
    // yaz-ztest includes a Bib-1 diagnostic with its rejected init response.
    assertThat(exception.getMessage())
        .startsWith("Z39.50 error: server " + TestServer.rejectedUrl() + " returned diagnostic: ");
    assertThat(exception.getCause()).isInstanceOf(Bib1Exception.class);
    assertThat(((Bib1Exception) exception.getCause()).getCode()).isEqualTo(1);
  }

  static void testAuth(String auth, String user, String group, String password) {
    Connection conn = new Connection("localhost", 210);

    RecordRetriever.setAuthOptions(conn, auth);
    assertThat(conn.option("user")).isEqualTo(user);
    assertThat(conn.option("group")).isEqualTo(group);
    assertThat(conn.option("password")).isEqualTo(password);
    conn.close();
  }

  @Test
  void testSetAuthOptions() {
    testAuth(null, null, null, null);
    testAuth(" ", "", null, null);
    testAuth(" a ", "a", null, null);
    testAuth("a/b", "a/b", null, null);
    testAuth(" a  b ", "a", null, "b");
    testAuth(" a  b c ", "a", "b", "c");
  }

}
