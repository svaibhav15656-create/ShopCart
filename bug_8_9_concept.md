BUGS 8 AND 9: WRONG HTTP STATUS CODES FOR ERRORS
================================================

SYMPTOMS
--------
Bug 8: When something does not exist, the API returns 400 Bad Request
instead of 404 Not Found.
  - GET /api/carts/999                         (unknown cart)
  - POST /api/carts/1/items with productId 999 (unknown product)
  - DELETE /api/carts/1/items/999              (unknown item)

Bug 9: When stock is too low at checkout, the API returns
500 "Something went wrong" instead of 409 Conflict.

ROOT CAUSES
-----------
File: src/main/java/com/shopcart/exception/GlobalExceptionHandler.java

Bug 8: A handler exists for ResourceNotFoundException, but it returns
HttpStatus.BAD_REQUEST (400). The exception and the message were right.
Only the status code was wrong.

Bug 9: InsufficientStockException had no handler at all. With no specific
rule, it fell into the catch-all handler for Exception, which returns
500 "Something went wrong".

THE FIXES
---------
Bug 8: change the status in the existing handler.

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(
            ResourceNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)   // was BAD_REQUEST
                .body(Map.of("error", ex.getMessage()));
    }

Bug 9: add a new handler.

    @ExceptionHandler(InsufficientStockException.class)
    public ResponseEntity<Map<String, String>> handleInsufficientStock(
            InsufficientStockException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)    // 409
                .body(Map.of("error", ex.getMessage()));
    }

CONCEPT 1: WHAT IS AN EXCEPTION
-------------------------------
An exception is the program's way of saying "I cannot continue, something
is wrong."

    throw new ResourceNotFoundException("Product not found: 999");

- "throw" stops the current method immediately. Lines after it do not run.
- The exception TYPE (ResourceNotFoundException) says what kind of
  problem it is.
- The MESSAGE ("Product not found: 999") explains it.

An exception travels backwards along the path the request came in on:

    Repository -> Service -> Controller -> Spring (the framework)

If nothing catches it, the user gets a crash or a generic error.

Custom exceptions in this project:
- ResourceNotFoundException   : cart, product or item does not exist
- UnauthorizedException       : user does not own the cart
- InsufficientStockException  : not enough stock

All three extend RuntimeException (unchecked). Spring rolls back a
@Transactional method automatically when an unchecked exception escapes.

CONCEPT 2: GLOBAL EXCEPTION HANDLER
-----------------------------------
@RestControllerAdvice marks a class that catches exceptions from every
controller in one place. Each @ExceptionHandler method is one rule:

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<...> handleUnauthorized(...) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", ex.getMessage()));
    }

Read it as a sentence:
"When an UnauthorizedException happens, reply with status 403 and the
exception's message."

Why it is useful:
- Services only throw exceptions. They do not decide HTTP status codes.
- All error-to-status decisions live in one file.
- Every endpoint gets consistent error responses automatically.

HOW SPRING PICKS A HANDLER
--------------------------
Spring chooses the MOST SPECIFIC handler that matches the exception type.
The order of methods in the file does not matter.

    ResourceNotFoundException  -> handleNotFound        (404)
    UnauthorizedException      -> handleUnauthorized    (403)
    InsufficientStockException -> handleInsufficientStock (409)
    Validation failure         -> handleValidation      (400)
    Anything else              -> handleGeneric         (500)

The handler for Exception is a safety net. It catches anything that has no
more specific rule. A forgotten handler (Bug 9) silently becomes a 500.

THE FULL FLOW OF AN ERROR
-------------------------
Example: add product 999 to a cart.

    1. Controller receives the request.
    2. Service.addItem runs.
    3. Repository finds no product 999.
    4. Service throws ResourceNotFoundException("Product not found: 999").
    5. Service stops. Nothing is saved.
    6. GlobalExceptionHandler catches it.
    7. The matching rule returns status 404 and {"error": "..."}.
    8. The caller receives that response.

HTTP STATUS CODES USED
----------------------
    200 OK                   Request succeeded.
    400 Bad Request          The request itself is invalid or malformed
                             (for example quantity 0).
    403 Forbidden            Identity is known but not allowed.
    404 Not Found            The thing asked for does not exist.
    409 Conflict             Request is valid, but the current state does
                             not allow it (for example not enough stock).
    500 Internal Server Error  Unexpected failure on the server side.

WHY 409 FOR OUT OF STOCK
------------------------
The request is well formed (not 400), the resource exists (not 404), and
the server did not break (not 500). The request conflicts with the current
state of the data, which is what 409 means. The README also requires it.

HOW TO RECOGNIZE THIS TYPE OF BUG
---------------------------------
- The message in the response is correct but the status number is wrong.
  The code knows what is wrong and reports it with the wrong code.
- A 500 "Something went wrong" for a problem the user can fix or cause
  (out of stock, bad input). Real 500s should be reserved for real
  surprises.
- Look in GlobalExceptionHandler:
    1. Is there a handler for this exception type?
    2. If yes, is the status correct?
    3. If no, add one.
- When a new custom exception is created, add its handler in the same
  change, so it does not fall into the catch-all.

HOW TO VERIFY
-------------
Restart the app.

Bug 8, unknown cart:
    GET /api/carts/999 with header X-User-Id: 1
    Expected: 404 and {"error":"Cart not found: 999"}

Bug 8, unknown product:
    POST /api/carts/1/items with {"productId":999,"quantity":1}
    Expected: 404

Bug 8, unknown item:
    DELETE /api/carts/1/items/999
    Expected: 404

Bug 9, out of stock:
    1. Add 3 Keyboards (productId 3) to cart 1. Stock is only 2.
    2. POST /api/carts/1/checkout
    Expected: 409 and {"error":"Not enough stock for Keyboard"}
    3. Check products in the H2 console: Keyboard stock is still 2.
       This also confirms the Bug 5 rollback.

KEY TAKEAWAYS
-------------
- Services throw exceptions. The global handler turns them into HTTP
  responses.
- Choose the status code by what went wrong, not by convenience.
- A missing handler is a bug that hides as a 500.
- Spring picks the most specific matching handler, and order in the file
  does not matter.