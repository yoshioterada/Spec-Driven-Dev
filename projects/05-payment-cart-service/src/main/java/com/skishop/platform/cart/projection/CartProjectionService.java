package com.skishop.platform.cart.projection;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.cart.domain.Cart;
import com.skishop.platform.cart.dto.CartDetailDto;
import com.skishop.platform.cart.repository.CartRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Cart projection service for CQRS read models.
 * Maintains Redis cache of cart views with cache-first retrieval.
 * Spec: §1.2, §3.1 - CQRS projections and Redis-backed read models
 */
@Service
public class CartProjectionService {
    
    private static final Logger log = LoggerFactory.getLogger(CartProjectionService.class);
    private static final String CART_VIEW_KEY_PREFIX = "cart:view:";
    private static final long CACHE_TTL_SECONDS = 300; // 5 minutes
    
    private final RedisTemplate<String, String> redisTemplate;
    private final CartRepository cartRepository;
    private final ObjectMapper objectMapper;
    
    public CartProjectionService(
            RedisTemplate<String, String> redisTemplate,
            CartRepository cartRepository,
            ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.cartRepository = cartRepository;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Get cart view with cache-first retrieval.
     * Checks Redis first, falls back to Postgres if not found.
     * 
     * @param cartId The cart ID
     * @return CartDetailDto if found
     */
    public Optional<CartDetailDto> getCartView(String cartId) {
        String cacheKey = CART_VIEW_KEY_PREFIX + cartId;
        
        try {
            // Try Redis first
            String cachedJson = redisTemplate.opsForValue().get(cacheKey);
            if (cachedJson != null) {
                log.debug("Cache hit for cart: {}", cartId);
                CartDetailDto dto = objectMapper.readValue(cachedJson, CartDetailDto.class);
                return Optional.of(dto);
            }
            
            // Fallback to database
            log.debug("Cache miss for cart: {}, fetching from database", cartId);
            Optional<Cart> cartOpt = cartRepository.findById(cartId);
            if (cartOpt.isEmpty()) {
                return Optional.empty();
            }
            
            Cart cart = cartOpt.get();
            CartDetailDto dto = CartDetailDto.fromCart(cart);
            
            // Warm up cache
            cacheCartView(cartId, dto);
            
            return Optional.of(dto);
            
        } catch (Exception e) {
            log.error("Error retrieving cart view for: {}", cartId, e);
            // Fallback to direct database read on error
            return cartRepository.findById(cartId)
                .map(CartDetailDto::fromCart);
        }
    }
    
    /**
     * Update cart projection in Redis cache.
     * Called after cart mutations to keep read model in sync.
     * 
     * @param cartId The cart ID
     * @param dto The cart detail DTO
     */
    public void cacheCartView(String cartId, CartDetailDto dto) {
        try {
            String cacheKey = CART_VIEW_KEY_PREFIX + cartId;
            String json = objectMapper.writeValueAsString(dto);
            redisTemplate.opsForValue().set(cacheKey, json, CACHE_TTL_SECONDS, TimeUnit.SECONDS);
            log.debug("Cached cart view: {}", cartId);
        } catch (Exception e) {
            log.error("Failed to cache cart view: {}", cartId, e);
            // Don't fail the operation if caching fails
        }
    }
    
    /**
     * Invalidate cart cache.
     * Called when cart is deleted or needs forced refresh.
     * 
     * @param cartId The cart ID
     */
    public void invalidateCartView(String cartId) {
        try {
            String cacheKey = CART_VIEW_KEY_PREFIX + cartId;
            redisTemplate.delete(cacheKey);
            log.debug("Invalidated cart view: {}", cartId);
        } catch (Exception e) {
            log.error("Failed to invalidate cart view: {}", cartId, e);
        }
    }
    
    /**
     * Refresh cart projection from database.
     * Useful for ensuring cache consistency.
     * 
     * @param cartId The cart ID
     */
    public void refreshCartView(String cartId) {
        cartRepository.findById(cartId).ifPresent(cart -> {
            CartDetailDto dto = CartDetailDto.fromCart(cart);
            cacheCartView(cartId, dto);
        });
    }
}
