# HTTP API

The robot server is a Ktor application defined in
[`RobotServerImpl.kt`](../robot-server-plugin/src/main/kotlin/com/intellij/remoterobot/RobotServerImpl.kt). The
client side of every endpoint is in
[`IdeRobotApi.kt`](../remote-robot/src/main/kotlin/com/intellij/remoterobot/client/IdeRobotApi.kt) (Retrofit) and
[`IdeRobotClient.kt`](../remote-robot/src/main/kotlin/com/intellij/remoterobot/client/IdeRobotClient.kt).

You normally never call it directly. It is documented here for debugging, for clients in other languages, and for
adding endpoints.

## Conventions

* Bodies are JSON (Gson, pretty-printed). Request bodies: `{"xpath": "..."}` for searches,
  `{"script": "...", "runInEdt": false}` for JavaScript, a serialized `ObjectContainer` for the deprecated lambda
  endpoints.
* A request the server could parse gets HTTP 200, even when the operation failed. Check `status`:

  ```json
  {
    "status": "SUCCESS",      // or "ERROR"
    "message": null,          // error message when status is ERROR
    "time": 12,               // server-side duration in ms
    "log": "",                // messages written with `log` in scripts
    "exception": { ... },     // serialized Throwable when status is ERROR
    "elementList": [ ... ],   // search endpoints
    "bytes": [ ... ],         // retrieve and screenshot endpoints: a JSON array of signed bytes
    "componentData": { ... }  // text extraction
  }
  ```

* A component is identified by the `id` returned in `elementList`:

  ```json
  { "id": "2f6c...", "className": "javax.swing.JButton", "name": null, "x": 10, "y": 20, "width": 80, "height": 28 }
  ```

  Ids are valid while the server keeps them ([lifetime](architecture.md#the-component-cache-and-fixture-lifetime)).
* `bytes` from `retrieveAny` endpoints are a Java-serialized object. Only a JVM client can read them. Screenshot
  `bytes` are a PNG file.

## Endpoints

### Health and tools

| Method | Path | Response |
|---|---|---|
| GET | `/hello` | `"Hello from idea"` |
| GET | `/` , `/hierarchy` | HTML page of the UI hierarchy (see [Writing tests](writing-tests.md#finding-locators-the-hierarchy-page)) |
| GET | `/recorder` | HTML page with the test recorder's current code |
| GET | `/highlight?x=&y=&width=&height=` | Moves the mouse to the centre of the rectangle; `"ok"` |
| GET | `/styles.css`, `/scripts.js`, `/xpathEditor.js`, `/updateButton.js`, `/img/*` | Static assets of the hierarchy page |

### Search by XPath

| Method | Path | Body | Result |
|---|---|---|---|
| POST | `/xpath/component` | `{"xpath"}` | Exactly one match, else `ERROR` |
| POST | `/xpath/{containerId}/component` | `{"xpath"}` | Exactly one match inside the container |
| POST | `/xpath/components` | `{"xpath"}` | All matches |
| POST | `/xpath/{containerId}/components` | `{"xpath"}` | All matches inside the container |

The server does not wait or retry; the client's `find` does that by calling `components` in a loop.

### JavaScript

| Method | Path | Body | Result |
|---|---|---|---|
| POST | `/js/execute` | `{"script", "runInEdt"}` | Runs the script |
| POST | `/{componentId}/js/execute` | `{"script", "runInEdt"}` | Runs it with `component` bound |
| POST | `/js/retrieveAny` | `{"script", "runInEdt"}` | `bytes` = serialized result |
| POST | `/{componentId}/js/retrieveAny` | `{"script", "runInEdt"}` | Same, with `component` bound |

With encryption on, `script` must be the Base64 ciphertext ([Configuration](configuration.md#encryption)).

### Component data and screenshots

| Method | Path | Result |
|---|---|---|
| POST | `/{componentId}/data` | `componentData.textDataList`: painted texts with `point` and `bundleKey` |
| GET | `/screenshot` | PNG of the whole screen in `bytes` |
| GET | `/{componentId}/screenshot?isPaintingMode=false` | PNG of the component's screen area, or of `component.paint()` when `true` |

### Deprecated lambda endpoints

Bodies are `ObjectContainer`s (class name, class bytes, serialized lambda, `runInEdt`) produced by `Function.pack()`.

| Method | Path |
|---|---|
| POST | `/component`, `/{id}/component`, `/components`, `/{id}/components` |
| POST | `/{id}/parentOfComponent` |
| POST | `/execute`, `/{id}/execute` |
| POST | `/retrieveAny`, `/{id}/retrieveAny`, `/{id}/retrieveText` |

## Trying it with curl

```bash
curl -s http://127.0.0.1:8082/hello

curl -s -X POST http://127.0.0.1:8082/xpath/components \
     -H 'Content-Type: application/json' \
     -d '{"xpath": "//div[@class=\"FlatWelcomeFrame\"]"}'

curl -s -X POST http://127.0.0.1:8082/js/execute \
     -H 'Content-Type: application/json' \
     -d '{"script": "log.info(String(com.intellij.openapi.application.ApplicationInfo.getInstance().getBuild()))", "runInEdt": false}'
```

The last call returns the build number in `log` (with a timestamp and ANSI colour codes around it). `retrieveAny` results are Java-serialized, so from non-JVM clients
prefer `execute` and `log.info(...)` for simple values.

## Adding an endpoint

1. Implement the operation in
   [`IdeRobot`](../robot-server-core/src/main/kotlin/com/intellij/remoterobot/services/IdeRobot.kt), returning
   `IdeRobot.Result<T>` via `getResult(...)` so logs, timing and exceptions are captured.
2. Add the route in `RobotServerImpl` using `dataResultRequest` or `commonRequest`.
3. If the response needs a new shape, add a data class to
   [`data/Responses.kt`](../remote-robot/src/main/kotlin/com/intellij/remoterobot/data/Responses.kt) (server side)
   and a matching response class in `remote-robot/.../client/` (client side), with the same JSON field names.
4. Add the Retrofit method to `IdeRobotApi`, a wrapper to `IdeRobotClient`, and a public API on `RemoteRobot` or
   `Fixture`.
5. Keep old routes. Published clients of older versions talk to newer servers and the other way round.
