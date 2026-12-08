import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:in_app_purchase/in_app_purchase.dart';

import 'api.dart';
import 'app_state.dart' as app_state;

class AppleIap {
  AppleIap._();

  static final AppleIap instance = AppleIap._();

  static const derivVipProductId = 'com.atg.atgmobile.vip.deriv.30d.v2';
  static const weltradeVipProductId = 'com.atg.atgmobile.vip.weltrade.30d';
  static const courseProductPrefix = 'com.atg.atgmobile.course.';

  final InAppPurchase _store = InAppPurchase.instance;
  bool _purchaseInProgress = false;
  final Map<String, ProductDetails> _products = {};
  Future<void> _productQueryTail = Future<void>.value();
  StreamSubscription<List<PurchaseDetails>>? _purchaseSubscription;
  Api? _api;
  String? _activeProductId;
  Completer<bool>? _activeResult;
  final Set<String> _processingPurchases = {};
  final Map<String, PurchaseDetails> _pendingPurchases = {};

  String courseProductId(int courseId) => '$courseProductPrefix$courseId';

  void start(Api api) {
    if (defaultTargetPlatform != TargetPlatform.iOS) return;
    _api = api;
    _purchaseSubscription ??= _store.purchaseStream.listen(
      _handlePurchases,
      onError: (Object error) {
        final result = _activeResult;
        if (result != null && !result.isCompleted) {
          result.completeError(ApiException('App Store purchase stream failed: $error'));
        }
      },
    );
  }

  Future<Map<String, ProductDetails>> products(Set<String> productIds) async {
    final previousQuery = _productQueryTail;
    final queryComplete = Completer<void>();
    _productQueryTail = queryComplete.future;
    await previousQuery;

    try {
      final missingIds =
          productIds.where((id) => !_products.containsKey(id)).toSet();
      if (missingIds.isNotEmpty && await _store.isAvailable()) {
        final response = await _store.queryProductDetails(missingIds);
        if (response.error != null) {
          throw ApiException(response.error!.message);
        }
        for (final product in response.productDetails) {
          if (missingIds.contains(product.id)) {
            _products[product.id] = product;
          }
        }
      }

      return {
        for (final productId in productIds)
          if (_products[productId] != null) productId: _products[productId]!,
      };
    } on ApiException {
      rethrow;
    } catch (error) {
      throw ApiException('Could not load App Store product details: $error');
    } finally {
      queryComplete.complete();
    }
  }

  Future<ProductDetails?> product(String productId) async {
    return (await products({productId}))[productId];
  }

  Future<bool> purchase(String productId, Api api) async {
    if (defaultTargetPlatform != TargetPlatform.iOS) {
      throw const ApiException('Apple in-app purchases are only available on iOS');
    }
    if (_purchaseInProgress) {
      throw const ApiException('Another App Store purchase is already in progress');
    }
    _purchaseInProgress = true;

    final result = Completer<bool>();
    try {
      start(api);
      if (!await _store.isAvailable()) {
        throw const ApiException('The App Store is not available on this device');
      }

      var accountToken = app_state.session.appAccountToken;
      if (accountToken == null || accountToken.isEmpty) {
        await app_state.session.saveUser(await api.me());
        accountToken = app_state.session.appAccountToken;
      }
      if (accountToken == null || accountToken.isEmpty) {
        throw const ApiException('Could not link this purchase to your ATG account');
      }

      final productDetails = await product(productId);
      if (productDetails == null) {
        throw ApiException('App Store product is not configured: $productId');
      }

      _activeProductId = productId;
      _activeResult = result;

      for (final entry in _pendingPurchases.entries.toList()) {
        if (entry.value.productID != productId) continue;
        if (!await _verifyAndComplete(entry.value, api)) {
          throw const ApiException('This App Store purchase is already being verified');
        }
        _pendingPurchases.remove(entry.key);
        return true;
      }

      final launched = await _store.buyNonConsumable(
        purchaseParam: PurchaseParam(
          productDetails: productDetails,
          applicationUserName: accountToken,
        ),
      );
      if (!launched) {
        throw const ApiException('The App Store could not start the purchase');
      }
      return await result.future.timeout(
        const Duration(minutes: 5),
        onTimeout: () => throw const ApiException(
          'App Store purchase confirmation timed out. Check your purchase history before retrying.',
        ),
      );
    } on ApiException {
      rethrow;
    } catch (error) {
      throw ApiException('App Store purchase failed: $error');
    } finally {
      _activeProductId = null;
      _activeResult = null;
      _purchaseInProgress = false;
    }
  }

  Future<void> _handlePurchases(List<PurchaseDetails> purchases) async {
    for (final purchase in purchases) {
      final result = _activeResult;
      if (purchase.status == PurchaseStatus.pending) continue;
      if (purchase.status == PurchaseStatus.canceled) {
        if (purchase.productID == _activeProductId &&
            result != null &&
            !result.isCompleted) {
          result.complete(false);
        }
        continue;
      }
      if (purchase.status == PurchaseStatus.error) {
        if (purchase.productID == _activeProductId &&
            result != null &&
            !result.isCompleted) {
          result.completeError(ApiException(
            purchase.error?.message ?? 'The App Store purchase failed',
          ));
        }
        continue;
      }
      if (purchase.status != PurchaseStatus.purchased &&
          purchase.status != PurchaseStatus.restored) {
        continue;
      }

      final transactionKey = purchase.verificationData.serverVerificationData;
      if (purchase.productID != _activeProductId ||
          result == null ||
          result.isCompleted) {
        _pendingPurchases[transactionKey] = purchase;
        continue;
      }
      try {
        final api = _api;
        if (api == null) {
          throw const ApiException('ATG API is not ready to verify the purchase');
        }
        final verified = await _verifyAndComplete(purchase, api);
        if (!verified) continue;
        if (!result.isCompleted) result.complete(true);
      } catch (error) {
        _pendingPurchases[transactionKey] = purchase;
        if (!result.isCompleted) {
          result.completeError(error is ApiException
              ? error
              : ApiException('Could not verify the App Store purchase: $error'));
        }
      }
    }
  }

  Future<bool> _verifyAndComplete(PurchaseDetails purchase, Api api) async {
    final transactionKey = purchase.verificationData.serverVerificationData;
    if (transactionKey.isEmpty) {
      throw const ApiException('The App Store did not provide a signed transaction');
    }
    if (!_processingPurchases.add(transactionKey)) return false;
    try {
      await api.verifyApplePurchase(
        productId: purchase.productID,
        signedTransaction: transactionKey,
      );
      if (purchase.pendingCompletePurchase) {
        await _store.completePurchase(purchase);
      }
      return true;
    } finally {
      _processingPurchases.remove(transactionKey);
    }
  }
}
