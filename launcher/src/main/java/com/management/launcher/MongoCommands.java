package com.management.launcher;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoException;
import com.mongodb.MongoSocketException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.model.Filters;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bson.Document;

/**
 * The administration commands the launcher sends to the MongoDB on one loopback port.
 *
 * <p>The connection is direct, because a member that was never initiated has no replica set to
 * discover.
 */
final class MongoCommands implements AutoCloseable {

  private static final Logger log = Logger.getLogger(MongoCommands.class.getName());

  /**
   * The name in the application's own connection string, in {@code application-local.properties}.
   */
  static final String REPLICA_SET = "rs0";

  private static final int CONNECT_SECONDS = 2;
  private static final int READ_SECONDS = 30;

  /** How the application stores an Admin: see {@code Account} in the application. */
  private static final String ACCOUNTS = "account";

  private static final String ROLE = "role";
  private static final String ADMIN = "ADMIN";

  private final int port;
  private final MongoClient client;

  MongoCommands(int port) {
    this.port = port;
    this.client =
        MongoClients.create(
            MongoClientSettings.builder()
                .applyConnectionString(
                    new ConnectionString("mongodb://" + member() + "/?directConnection=true"))
                .applyToClusterSettings(
                    cluster -> cluster.serverSelectionTimeout(CONNECT_SECONDS, TimeUnit.SECONDS))
                .applyToSocketSettings(socket ->
                    socket
                        .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
                        .readTimeout(READ_SECONDS, TimeUnit.SECONDS))
                .build());
  }

  private String member() {
    return "127.0.0.1:" + port;
  }

  /** The process id the server gives for itself, or empty when it gives none. */
  OptionalLong processId() {
    try {
      return OptionalLong.of(
          admin(new Document("serverStatus", 1)).get("pid", Number.class).longValue());
    } catch (MongoException noAnswer) {
      log.log(Level.FINE, "No process id from MongoDB on port " + port, noAnswer);
      return OptionalLong.empty();
    }
  }

  /**
   * Initiates the replica set unless that was done before. The member is named, or MongoDB stores
   * the machine's host name, and the application cannot reach it by that name offline.
   */
  void initiateOnce() {
    if (admin(new Document("hello", 1)).containsKey("setName")) {
      return;
    }
    log.info("Initiating the replica set");
    Document member = new Document("_id", 0).append("host", member());
    admin(
        new Document(
            "replSetInitiate",
            new Document("_id", REPLICA_SET).append("members", List.of(member))));
  }

  boolean isWritable() {
    try {
      return admin(new Document("hello", 1)).getBoolean("isWritablePrimary", false);
    } catch (MongoException notYet) {
      log.log(Level.FINE, "MongoDB is not writable yet", notYet);
      return false;
    }
  }

  boolean hasAdmin(String database) {
    return client
            .getDatabase(database)
            .getCollection(ACCOUNTS)
            .find(Filters.eq(ROLE, ADMIN))
            .first()
        != null;
  }

  /**
   * Tells the server to shut down cleanly. The caller sees whether it did by its process. {@code
   * force} is not needed: MongoDB 8.0 lets a primary with no other member go at once.
   */
  void shutdown() {
    try {
      admin(new Document("shutdown", 1));
    } catch (MongoSocketException closed) {
      log.log(Level.FINE, "MongoDB closed the connection as it shut down", closed);
    } catch (MongoException refused) {
      log.log(Level.WARNING, "MongoDB refused to shut down", refused);
    }
  }

  private Document admin(Document command) {
    return client.getDatabase("admin").runCommand(command);
  }

  @Override
  public void close() {
    client.close();
  }
}
