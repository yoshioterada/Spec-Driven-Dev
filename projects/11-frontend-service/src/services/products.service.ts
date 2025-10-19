import { Injectable, Logger, Inject, Optional } from '@nestjs/common';
import { ProductSearchFilters, ProductListItem, ProductSearchResponse } from '../controllers/products.controller';
import { IInventoryClient } from '../clients/downstream-client.interface';
import { ICatalogClient } from '../clients/downstream-client.interface';
import { DOWNSTREAM_CLIENT_TOKENS } from '../clients/downstream-client.tokens';

@Injectable()
export class ProductsService {
  private readonly logger = new Logger(ProductsService.name);

  constructor(
    @Optional() @Inject(DOWNSTREAM_CLIENT_TOKENS.INVENTORY)
    private readonly inventoryClient?: IInventoryClient,
    @Optional() @Inject(DOWNSTREAM_CLIENT_TOKENS.CATALOG)
    private readonly catalogClient?: ICatalogClient,
  ) {}

  async searchProducts(filters: ProductSearchFilters): Promise<ProductSearchResponse> {
    try {
      this.logger.debug(`Searching products with filters: ${JSON.stringify(filters)}`);

      // Get catalog data (placeholder - implement when catalog service is ready)
      const catalogProducts = await this.getCatalogProducts(filters);
      
      // Get inventory data for each product
      const productsWithInventory = await this.enrichWithInventoryData(catalogProducts);
      
      // Apply filters
      const filteredProducts = this.applyFilters(productsWithInventory, filters);
      
      // Apply sorting
      const sortedProducts = this.applySorting(filteredProducts, filters.sortBy || 'default');
      
      // Apply pagination
      const page = filters.page || 0;
      const size = filters.size || 20;
      const startIndex = page * size;
      const endIndex = startIndex + size;
      const paginatedProducts = sortedProducts.slice(startIndex, endIndex);
      
      // Generate filter metadata
      const filterMetadata = this.generateFilterMetadata(filteredProducts);
      
      const result: ProductSearchResponse = {
        products: paginatedProducts,
        totalCount: filteredProducts.length,
        currentPage: page,
        totalPages: Math.ceil(filteredProducts.length / size),
        filters: filterMetadata,
      };
      
      this.logger.debug(`Found ${result.totalCount} products, returning page ${page + 1}/${result.totalPages}`);
      
      return result;

    } catch (error) {
      this.logger.error(`Failed to search products: ${error.message}`, error.stack);
      
      // Return fallback data
      return this.getFallbackProductData(filters);
    }
  }

  async getCategories(): Promise<{
    categories: Array<{
      name: string;
      displayName: string;
      productCount: number;
      subcategories: Array<{
        name: string;
        displayName: string;
        productCount: number;
      }>;
    }>;
  }> {
    try {
      this.logger.debug('Fetching product categories');

      // For now, return static categories until catalog service is fully integrated
      const categories = [
        {
          name: 'ski',
          displayName: 'スキー',
          productCount: 45,
          subcategories: [
            { name: 'all-mountain', displayName: 'オールマウンテン', productCount: 15 },
            { name: 'racing', displayName: 'レーシング', productCount: 12 },
            { name: 'freestyle', displayName: 'フリースタイル', productCount: 10 },
            { name: 'touring', displayName: 'ツーリング', productCount: 8 },
          ],
        },
        {
          name: 'snowboard',
          displayName: 'スノーボード',
          productCount: 38,
          subcategories: [
            { name: 'all-mountain', displayName: 'オールマウンテン', productCount: 14 },
            { name: 'freestyle', displayName: 'フリースタイル', productCount: 12 },
            { name: 'freeride', displayName: 'フリーライド', productCount: 8 },
            { name: 'splitboard', displayName: 'スプリットボード', productCount: 4 },
          ],
        },
        {
          name: 'wear',
          displayName: 'ウェア',
          productCount: 67,
          subcategories: [
            { name: 'jacket', displayName: 'ジャケット', productCount: 25 },
            { name: 'pants', displayName: 'パンツ', productCount: 20 },
            { name: 'base-layer', displayName: 'ベースレイヤー', productCount: 15 },
            { name: 'mid-layer', displayName: 'ミドルレイヤー', productCount: 7 },
          ],
        },
        {
          name: 'accessories',
          displayName: 'アクセサリー',
          productCount: 89,
          subcategories: [
            { name: 'goggles', displayName: 'ゴーグル', productCount: 22 },
            { name: 'helmets', displayName: 'ヘルメット', productCount: 18 },
            { name: 'gloves', displayName: 'グローブ', productCount: 15 },
            { name: 'boots', displayName: 'ブーツ', productCount: 20 },
            { name: 'bindings', displayName: 'ビンディング', productCount: 14 },
          ],
        },
      ];

      this.logger.debug(`Retrieved ${categories.length} categories`);

      return { categories };

    } catch (error) {
      this.logger.error(`Failed to fetch categories: ${error.message}`, error.stack);
      
      // Return minimal fallback
      return {
        categories: [
          {
            name: 'all',
            displayName: 'すべて',
            productCount: 0,
            subcategories: [],
          },
        ],
      };
    }
  }

  private async getCatalogProducts(filters: ProductSearchFilters): Promise<ProductListItem[]> {
    // Temporary mock data - replace with actual catalog service call
    const mockProducts: ProductListItem[] = [
      {
        sku: 'ROX-HA-GS-2024',
        name: 'Rossignol Hero Athlete FIS GS',
        price: 158000,
        originalPrice: 180000,
        imageUrl: '/images/products/rossignol-hero-athlete.jpg',
        category: 'ski',
        subcategory: 'racing',
        brand: 'Rossignol',
        inStock: true,
        availableQuantity: 0, // Will be populated from inventory
        tags: ['レーシング', 'ジャイアントスラローム', 'FIS公認'],
        isOnSale: true,
        saleEndDate: '2024-12-31T23:59:59Z',
      },
      {
        sku: 'ATO-X9-GS-2024',
        name: 'Atomic Redster X9 WC GS',
        price: 165000,
        imageUrl: '/images/products/atomic-redster-x9.jpg',
        category: 'ski',
        subcategory: 'racing',
        brand: 'Atomic',
        inStock: true,
        availableQuantity: 0,
        tags: ['レーシング', 'ジャイアントスラローム', 'ワールドカップ'],
        isOnSale: false,
      },
      {
        sku: 'ATO-RG9-SL-2024',
        name: 'Atomic Redster G9 FIS SL',
        price: 148000,
        imageUrl: '/images/products/atomic-redster-g9.jpg',
        category: 'ski',
        subcategory: 'racing',
        brand: 'Atomic',
        inStock: true,
        availableQuantity: 0,
        tags: ['スラローム', 'レーシング', 'FIS公認'],
        isOnSale: false,
      },
      {
        sku: 'SAL-RR-SL-2024',
        name: 'Salomon S/Race Rush SL',
        price: 135000,
        originalPrice: 155000,
        imageUrl: '/images/products/salomon-srace-rush.jpg',
        category: 'ski',
        subcategory: 'racing',
        brand: 'Salomon',
        inStock: true,
        availableQuantity: 0,
        tags: ['スラローム', 'レーシング', 'Salomon'],
        isOnSale: true,
        saleEndDate: '2024-11-30T23:59:59Z',
      },
      {
        sku: 'VOL-RTM-AM-2024',
        name: 'Völkl RTM 86 All Mountain',
        price: 89000,
        imageUrl: '/images/products/volkl-rtm-86.jpg',
        category: 'ski',
        subcategory: 'all-mountain',
        brand: 'Völkl',
        inStock: true,
        availableQuantity: 0,
        tags: ['オールマウンテン', 'カービング', 'Völkl'],
        isOnSale: false,
      },
      {
        sku: 'K2-IK-FS-2024',
        name: 'K2 iKonic Freestyle',
        price: 78000,
        originalPrice: 98000,
        imageUrl: '/images/products/k2-ikonic-freestyle.jpg',
        category: 'ski',
        subcategory: 'freestyle',
        brand: 'K2',
        inStock: true,
        availableQuantity: 0,
        tags: ['フリースタイル', 'パーク', 'K2'],
        isOnSale: true,
        saleEndDate: '2024-12-15T23:59:59Z',
      },
      {
        sku: 'BUR-CU-AM-2024',
        name: 'Burton Custom Snowboard',
        price: 72000,
        imageUrl: '/images/products/burton-custom.jpg',
        category: 'snowboard',
        subcategory: 'all-mountain',
        brand: 'Burton',
        inStock: true,
        availableQuantity: 0,
        tags: ['オールマウンテン', 'カービング', 'Burton'],
        isOnSale: false,
      },
      {
        sku: 'LIB-TRS-FS-2024',
        name: 'Lib Tech T.Rice Pro HP',
        price: 85000,
        originalPrice: 95000,
        imageUrl: '/images/products/libtech-trice-pro.jpg',
        category: 'snowboard',
        subcategory: 'freeride',
        brand: 'Lib Tech',
        inStock: true,
        availableQuantity: 0,
        tags: ['フリーライド', 'パウダー', 'Lib Tech'],
        isOnSale: true,
        saleEndDate: '2024-11-25T23:59:59Z',
      },
    ];

    return mockProducts;
  }

  private async enrichWithInventoryData(products: ProductListItem[]): Promise<ProductListItem[]> {
    const enrichedProducts: ProductListItem[] = [];

    for (const product of products) {
      try {
        // Get stock level from inventory service if available
        if (this.inventoryClient) {
          const stockLevel = await this.inventoryClient.getStockLevel(product.sku);
          
          enrichedProducts.push({
            ...product,
            inStock: stockLevel.available > 0,
            availableQuantity: stockLevel.available,
          });
        } else {
          // Fallback when inventory client is not available
          this.logger.debug(`Inventory client not available, using fallback for SKU ${product.sku}`);
          enrichedProducts.push({
            ...product,
            inStock: true, // Assume in stock
            availableQuantity: 10, // Conservative fallback quantity
          });
        }

      } catch (error) {
        this.logger.warn(`Failed to get inventory for SKU ${product.sku}: ${error.message}`);
        
        // Use fallback values
        enrichedProducts.push({
          ...product,
          inStock: true, // Assume in stock if inventory check fails
          availableQuantity: 5, // Conservative fallback quantity
        });
      }
    }

    return enrichedProducts;
  }

  private applyFilters(products: ProductListItem[], filters: ProductSearchFilters): ProductListItem[] {
    let filtered = [...products];

    // Keyword filter
    if (filters.keyword) {
      const keyword = filters.keyword.toLowerCase();
      filtered = filtered.filter(product =>
        product.name.toLowerCase().includes(keyword) ||
        product.brand?.toLowerCase().includes(keyword) ||
        product.tags.some(tag => tag.toLowerCase().includes(keyword))
      );
    }

    // Category filter
    if (filters.category) {
      filtered = filtered.filter(product => product.category === filters.category);
    }

    // Subcategory filter
    if (filters.subcategory) {
      filtered = filtered.filter(product => product.subcategory === filters.subcategory);
    }

    // Price range filter
    if (filters.minPrice !== undefined) {
      filtered = filtered.filter(product => product.price >= filters.minPrice!);
    }
    if (filters.maxPrice !== undefined) {
      filtered = filtered.filter(product => product.price <= filters.maxPrice!);
    }

    // In stock filter
    if (filters.inStockOnly) {
      filtered = filtered.filter(product => product.inStock);
    }

    // Sale only filter
    if (filters.saleOnly) {
      filtered = filtered.filter(product => product.isOnSale);
    }

    return filtered;
  }

  private applySorting(products: ProductListItem[], sortBy: string): ProductListItem[] {
    const sorted = [...products];

    switch (sortBy) {
      case 'price_low':
        return sorted.sort((a, b) => a.price - b.price);
      
      case 'price_high':
        return sorted.sort((a, b) => b.price - a.price);
      
      case 'name':
        return sorted.sort((a, b) => a.name.localeCompare(b.name, 'ja'));
      
      case 'popularity':
        // For now, sort by availability (more available = more popular)
        return sorted.sort((a, b) => b.availableQuantity - a.availableQuantity);
      
      case 'default':
      default:
        // Default: prioritize sale items, then by category, then by price
        return sorted.sort((a, b) => {
          if (a.isOnSale !== b.isOnSale) {
            return a.isOnSale ? -1 : 1; // Sale items first
          }
          if (a.category !== b.category) {
            return a.category.localeCompare(b.category);
          }
          return a.price - b.price;
        });
    }
  }

  private generateFilterMetadata(products: ProductListItem[]): {
    categories: Array<{ name: string; count: number }>;
    brands: Array<{ name: string; count: number }>;
    priceRange: { min: number; max: number };
  } {
    const categoryCount = new Map<string, number>();
    const brandCount = new Map<string, number>();
    let minPrice = Number.MAX_VALUE;
    let maxPrice = 0;

    products.forEach(product => {
      // Count categories
      const currentCount = categoryCount.get(product.category) || 0;
      categoryCount.set(product.category, currentCount + 1);

      // Count brands
      if (product.brand) {
        const currentBrandCount = brandCount.get(product.brand) || 0;
        brandCount.set(product.brand, currentBrandCount + 1);
      }

      // Track price range
      minPrice = Math.min(minPrice, product.price);
      maxPrice = Math.max(maxPrice, product.price);
    });

    return {
      categories: Array.from(categoryCount.entries()).map(([name, count]) => ({
        name,
        count,
      })),
      brands: Array.from(brandCount.entries()).map(([name, count]) => ({
        name,
        count,
      })),
      priceRange: {
        min: minPrice === Number.MAX_VALUE ? 0 : minPrice,
        max: maxPrice,
      },
    };
  }

  private getFallbackProductData(filters: ProductSearchFilters): ProductSearchResponse {
    // Return minimal fallback response when services are unavailable
    return {
      products: [],
      totalCount: 0,
      currentPage: filters.page || 0,
      totalPages: 0,
      filters: {
        categories: [],
        brands: [],
        priceRange: { min: 0, max: 0 },
      },
    };
  }
}