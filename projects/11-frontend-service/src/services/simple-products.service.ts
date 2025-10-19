import { Injectable, Logger } from '@nestjs/common';
import { ProductSearchFilters, ProductListItem, ProductSearchResponse } from '../controllers/products.controller';

@Injectable()
export class SimpleProductsService {
  private readonly logger = new Logger(SimpleProductsService.name);

  async searchProducts(filters: ProductSearchFilters): Promise<ProductSearchResponse> {
    try {
      this.logger.debug(`Searching products with filters: ${JSON.stringify(filters)}`);

      // Get mock catalog data
      const catalogProducts = this.getMockProducts();
      
      // Apply filters
      const filteredProducts = this.applyFilters(catalogProducts, filters);
      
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

  private getMockProducts(): ProductListItem[] {
    return [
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
        availableQuantity: 8,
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
        availableQuantity: 5,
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
        availableQuantity: 12,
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
        availableQuantity: 3,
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
        availableQuantity: 15,
        tags: ['オールマウンテン', 'カービング', 'Völkl'],
        isOnSale: false,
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
        availableQuantity: 7,
        tags: ['オールマウンテン', 'カービング', 'Burton'],
        isOnSale: false,
      },
    ];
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
        return sorted.sort((a, b) => b.availableQuantity - a.availableQuantity);
      
      case 'default':
      default:
        return sorted.sort((a, b) => {
          if (a.isOnSale !== b.isOnSale) {
            return a.isOnSale ? -1 : 1;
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
      const currentCount = categoryCount.get(product.category) || 0;
      categoryCount.set(product.category, currentCount + 1);

      if (product.brand) {
        const currentBrandCount = brandCount.get(product.brand) || 0;
        brandCount.set(product.brand, currentBrandCount + 1);
      }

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