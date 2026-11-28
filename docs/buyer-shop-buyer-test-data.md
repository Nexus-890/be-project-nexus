# Buyer cart and order data

Buyer cart and order reads require a valid Keycloak access token and an ACTIVE
profile. Existing local demo records, if present, remain persisted across service
restarts; this document does not assert a particular database's current contents.

Create or update cart items with the authenticated cart API. Checkout validates
the current catalog price and stock, then creates order-group and seller-order
snapshots. Use the owner's order API to inspect those snapshots and history.
Manually setting an order to PAID does not establish a completed payment workflow.

Follow [local setup](buyer-shop-data-setup.md) for services and identity-provider
configuration. Test fixtures stay isolated from application databases.
