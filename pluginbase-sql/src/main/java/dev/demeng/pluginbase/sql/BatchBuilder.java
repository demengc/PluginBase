/*
 * MIT License
 *
 * Copyright (c) 2026 Demeng Chen
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package dev.demeng.pluginbase.sql;

import be.bendem.sqlstreams.util.SqlConsumer;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import org.intellij.lang.annotations.Language;
import org.jetbrains.annotations.NotNull;

/**
 * Represents a statement meant to be executed more than a single time. It will be executed all at
 * once, using a single database connection.
 *
 * <p>Pass it to {@link ISql#executeBatchStrict(BatchBuilder)} for an atomic batch that reports
 * failures, or to {@link ISql#executeBatch(BatchBuilder)} (or {@link #execute()}) for a best-effort
 * batch.
 */
public class BatchBuilder {

  /** The {@link Sql} that owns this batch builder. */
  @NotNull private final Sql owner;

  /** The statement to be executed. */
  @NotNull @Getter private final String statement;

  /** The PreparedStatement handlers for this batch. */
  @NotNull @Getter private final List<SqlConsumer<PreparedStatement>> handlers = new ArrayList<>();

  public BatchBuilder(@NotNull final Sql owner, @NotNull @Language("SQL") final String statement) {
    this.owner = owner;
    this.statement = statement;
  }

  /**
   * Adds a handler which will be used on the statement.
   *
   * @param handler A new statement handler
   * @return this
   */
  @NotNull
  public BatchBuilder batch(@NotNull final SqlConsumer<PreparedStatement> handler) {
    handlers.add(handler);
    return this;
  }

  /**
   * Executes the statement for this batch, with the handlers used to prepare it, using the
   * best-effort {@link Sql#executeBatch(BatchBuilder)}.
   *
   * <p>Failures are logged and swallowed, so this method never actually throws {@link
   * SQLException}. The {@code throws} clause remains only so that existing callers that catch it
   * keep compiling. Use {@link Sql#executeBatchStrict(BatchBuilder)} to observe failures.
   *
   * @throws SQLException Never thrown
   */
  public void execute() throws SQLException {
    owner.executeBatch(this);
  }

  /**
   * Resets this BatchBuilder's handlers, making it possible to be reused.
   *
   * @return this
   */
  @NotNull
  public BatchBuilder reset() {
    handlers.clear();
    return this;
  }

  /**
   * Copies this builder, so that an asynchronous execution runs the batch as it was when it was
   * submitted even if this builder is changed or reset afterward.
   *
   * @return A new builder with the same owner, statement and handlers
   */
  @NotNull
  BatchBuilder snapshot() {
    final BatchBuilder copy = new BatchBuilder(owner, statement);
    copy.handlers.addAll(handlers);
    return copy;
  }
}
