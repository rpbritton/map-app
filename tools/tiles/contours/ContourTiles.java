package com.rpbritton.mapapp.tiles;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Generates transparent raster contour overlay tiles (20 m interval, 100 m index lines) from
 * Mapzen terrarium DEM tiles.
 *
 * <p>Input layout: {@code <dem-dir>/14/<x>/<y>.png} (z14 terrarium tiles). The tool samples the
 * DEM at z14 resolution and downsamples for z11-z13. Output is an MBTiles file usable as a raster
 * overlay layer in the app's local tile server.
 *
 * <pre>
 * java ContourTiles --dem-dir=dem --output=out/contours.mbtiles \
 *     --west=9.44 --south=47.02 --east=9.68 --north=47.30
 * </pre>
 */
public class ContourTiles {

  private static final int DEM_ZOOM = 14;
  private static final int MIN_ZOOM = 11;
  private static final int MAX_ZOOM = 14;
  private static final int INTERVAL_M = 20;
  private static final int INDEX_INTERVAL_M = 100;

  private static final Color MINOR = new Color(146, 143, 137, 88);
  private static final Color INDEX = new Color(124, 121, 114, 158);

  public static void main(String[] args) throws Exception {
    String demDir = "dem";
    String output = "out/contours.mbtiles";
    double west = 9.44, south = 47.02, east = 9.68, north = 47.30;
    for (String a : args) {
      if (a.startsWith("--dem-dir=")) demDir = a.substring(10);
      if (a.startsWith("--output=")) output = a.substring(9);
      if (a.startsWith("--west=")) west = Double.parseDouble(a.substring(7));
      if (a.startsWith("--south=")) south = Double.parseDouble(a.substring(8));
      if (a.startsWith("--east=")) east = Double.parseDouble(a.substring(7));
      if (a.startsWith("--north=")) north = Double.parseDouble(a.substring(8));
    }

    Dem dem = new Dem(Path.of(demDir));
    Path outPath = Path.of(output);
    Files.createDirectories(outPath.toAbsolutePath().getParent());
    Files.deleteIfExists(outPath);

    try (Connection con = DriverManager.getConnection("jdbc:sqlite:" + outPath)) {
      con.createStatement().execute(
        "CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)");
      con.createStatement().execute(
        "CREATE UNIQUE INDEX tile_index ON tiles (zoom_level, tile_column, tile_row)");
      con.createStatement().execute("CREATE TABLE metadata (name TEXT, value TEXT)");

      int written = 0;
      try (PreparedStatement insert = con.prepareStatement(
        "INSERT OR REPLACE INTO tiles VALUES (?, ?, ?, ?)")) {
        for (int z = MIN_ZOOM; z <= MAX_ZOOM; z++) {
          int minX = lonToX(west, z);
          int maxX = lonToX(east, z);
          int minY = latToY(north, z);
          int maxY = latToY(south, z);
          for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
              byte[] png = renderTile(dem, z, x, y);
              insert.setInt(1, z);
              insert.setInt(2, x);
              insert.setInt(3, (1 << z) - 1 - y); // TMS
              insert.setBytes(4, png);
              insert.addBatch();
              written++;
            }
          }
        }
        insert.executeBatch();
      }

      try (PreparedStatement meta = con.prepareStatement("INSERT OR REPLACE INTO metadata VALUES (?, ?)")) {
        String[][] rows = {
          {"name", "map-app demo contours"},
          {"format", "png"},
          {"type", "overlay"},
          {"bounds", west + "," + south + "," + east + "," + north},
          {"minzoom", String.valueOf(MIN_ZOOM)},
          {"maxzoom", String.valueOf(MAX_ZOOM)},
          {"attribution", "Contours derived from Mapzen/Amazon Elevation Tiles"},
        };
        for (String[] kv : rows) {
          meta.setString(1, kv[0]);
          meta.setString(2, kv[1]);
          meta.addBatch();
        }
        meta.executeBatch();
      }
      System.out.println("Wrote " + written + " contour tiles to " + outPath);
    }
  }

  private static byte[] renderTile(Dem dem, int z, int x, int y) throws Exception {
    int scale = 1 << (DEM_ZOOM - z);
    // 257 x 257 sample grid spanning the tile's full extent (world pixel coordinates at DEM zoom).
    int basePx = x * 256 * scale;
    int basePy = y * 256 * scale;
    double[][] elev = new double[257][257];
    for (int j = 0; j <= 256; j++) {
      for (int i = 0; i <= 256; i++) {
        elev[j][i] = dem.elevationAt(basePx + i * scale, basePy + j * scale);
      }
    }

    BufferedImage img = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = img.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setStroke(new BasicStroke(1.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.setColor(MINOR);

    double[][] pts = new double[4][2];
    for (int j = 0; j < 256; j++) {
      for (int i = 0; i < 256; i++) {
        double a = elev[j][i];
        double b = elev[j][i + 1];
        double c = elev[j + 1][i + 1];
        double d = elev[j + 1][i];
        double min = Math.min(Math.min(a, b), Math.min(c, d));
        double max = Math.max(Math.max(a, b), Math.max(c, d));
        int first = (int) Math.ceil(min / INTERVAL_M);
        int last = (int) Math.floor(max / INTERVAL_M);
        for (int k = first; k <= last; k++) {
          double level = k * (double) INTERVAL_M;
          int n = crossings(pts, a, b, c, d, level, i, j);
          if (n < 2) continue;
          boolean isIndex = Math.round(level) % INDEX_INTERVAL_M == 0;
          g.setColor(isIndex ? INDEX : MINOR);
          g.setStroke(new BasicStroke(isIndex ? 1.35f : 0.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          if (n == 2) {
            g.drawLine((int) Math.round(pts[0][0]), (int) Math.round(pts[0][1]),
              (int) Math.round(pts[1][0]), (int) Math.round(pts[1][1]));
          } else {
            // Saddle: two separate segments.
            g.drawLine((int) Math.round(pts[0][0]), (int) Math.round(pts[0][1]),
              (int) Math.round(pts[1][0]), (int) Math.round(pts[1][1]));
            g.drawLine((int) Math.round(pts[2][0]), (int) Math.round(pts[2][1]),
              (int) Math.round(pts[3][0]), (int) Math.round(pts[3][1]));
          }
        }
      }
    }
    g.dispose();

    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
    ImageIO.write(img, "png", bos);
    return bos.toByteArray();
  }

  /** Collects edge crossings of the cell (a top-left, b top-right, c bottom-right, d bottom-left). */
  private static int crossings(double[][] out, double a, double b, double c, double d,
                               double level, int i, int j) {
    int n = 0;
    if ((a < level) != (b < level)) {
      out[n][0] = i + (level - a) / (b - a);
      out[n][1] = j;
      n++;
    }
    if ((b < level) != (c < level)) {
      out[n][0] = i + 1;
      out[n][1] = j + (level - b) / (c - b);
      n++;
    }
    if ((d < level) != (c < level)) {
      out[n][0] = i + (level - d) / (c - d);
      out[n][1] = j + 1;
      n++;
    }
    if ((a < level) != (d < level)) {
      out[n][0] = i;
      out[n][1] = j + (level - a) / (d - a);
      n++;
    }
    return n;
  }

  private static int lonToX(double lon, int z) {
    return (int) Math.floor((lon + 180.0) / 360.0 * (1 << z));
  }

  private static int latToY(double lat, int z) {
    double r = Math.toRadians(lat);
    return (int) Math.floor((1.0 - Math.log(Math.tan(r) + 1.0 / Math.cos(r)) / Math.PI) / 2.0 * (1 << z));
  }

  /** Terrarium DEM tile reader. */
  private static final class Dem {
    private final Path dir;
    private final java.util.Map<String, BufferedImage> cache = new java.util.HashMap<>();
    private final List<String> missing = new ArrayList<>();

    Dem(Path dir) {
      this.dir = dir;
    }

    double elevationAt(int globalPx, int globalPy) throws Exception {
      int tx = globalPx >> 8;
      int ty = globalPy >> 8;
      int px = globalPx & 255;
      int py = globalPy & 255;
      String key = DEM_ZOOM + "/" + tx + "/" + ty;
      BufferedImage img = cache.get(key);
      if (img == null) {
        Path p = dir.resolve(key + ".png");
        if (Files.exists(p)) {
          img = ImageIO.read(p.toFile());
        }
        if (img == null) {
          if (missing.size() < 5) missing.add(key);
          img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        }
        cache.put(key, img);
      }
      int rgb = img.getRGB(Math.min(px, img.getWidth() - 1), Math.min(py, img.getHeight() - 1)) & 0xFFFFFF;
      int r = (rgb >> 16) & 0xFF;
      int gg = (rgb >> 8) & 0xFF;
      int b = rgb & 0xFF;
      return (r * 256.0 + gg + b / 256.0) - 32768.0;
    }
  }
}
