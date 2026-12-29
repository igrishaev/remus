(ns http-resp-test
  (:require
   [clojure.java.io :as io]
   [clojure.test :refer [is deftest testing]]
   [remus :as r])
  (:import
   [com.sun.net.httpserver HttpExchange HttpHandler HttpServer]
   [java.io ByteArrayInputStream IOException]
   java.net.InetSocketAddress))


(def feed-path "resources/empty.xml")


(defn handle-feed [^HttpExchange exchange]
  (if (-> exchange .getRequestHeaders (.getFirst "If-None-Match"))
    (.sendResponseHeaders exchange 304 -1)
    (do
      (-> exchange .getResponseHeaders (.set "Content-Type" "text/xml"))
      (.sendResponseHeaders exchange 200 0)
      (io/copy (io/file feed-path) (.getResponseBody exchange))))
  (.close exchange))


(defn start-server ^HttpServer []
  (doto (HttpServer/create (new InetSocketAddress "127.0.0.1" 0) 0)
    (.createContext "/" (reify HttpHandler
                          (handle [_ exchange]
                            (handle-feed exchange))))
    (.start)))


(defn make-body [closed?]
  (proxy [ByteArrayInputStream] [(-> feed-path slurp .getBytes)]
    (close []
      (reset! closed? true))))


(defn make-resp [status content-type body]
  {:status status
   :headers (if content-type {"content-type" content-type} {})
   :body body
   :request {:uri "http://test"}})


(deftest test-parse-url
  (let [server (start-server)
        url (str "http://127.0.0.1:" (-> server .getAddress .getPort))]
    (try
      (testing "200"
        (let [{:keys [response feed]} (r/parse-url url)]
          (is (= 200 (:status response)))
          (is (= "rss_2.0" (:feed-type feed)))))
      (testing "304"
        (let [{:keys [response feed]}
              (r/parse-url url {:headers {"If-None-Match" "abc"}})]
          (is (= 304 (:status response)))
          (is (nil? feed))))
      (finally
        (.stop server 0)))))


(deftest test-content-type-option
  (testing "no header"
    (is (= "rss_2.0"
           (-> (make-resp 200 nil (io/input-stream feed-path))
               (r/parse-http-resp {:content-type "application/xml"})
               :feed-type))))
  (testing "XML header, non-XML option"
    (doseq [opt [{:content-type "application/rss" :lenient true}
                 {:content-type nil}]]
      (is (= "rss_2.0"
             (-> (make-resp 200 "text/xml" (io/input-stream feed-path))
                 (r/parse-http-resp opt)
                 :feed-type)))))
  (testing "non-XML header, XML option"
    (is (= "rss_2.0"
           (-> (make-resp 200 "text/html" (io/input-stream feed-path))
               (r/parse-http-resp {:content-type "text/xml; charset=UTF-8"})
               :feed-type)))))


(deftest test-body-closed
  (testing "304"
    (let [closed? (atom false)]
      (is (nil? (r/parse-http-resp (make-resp 304 nil (make-body closed?)))))
      (is @closed?)))
  (testing "non-200"
    (let [closed? (atom false)]
      (is (thrown-with-msg?
           RuntimeException
           #"Non-200 status code, status: 404, url: http://test, content-type: text/html"
           (r/parse-http-resp (make-resp 404 "text/html" (make-body closed?)))))
      (is @closed?)))
  (testing "non-XML"
    (doseq [content-type ["text/html" nil]]
      (let [closed? (atom false)]
        (is (thrown-with-msg?
             RuntimeException #"Non-XML response, status: 200"
             (r/parse-http-resp (make-resp 200 content-type (make-body closed?)))))
        (is @closed?)))))


(deftest test-body-edge-cases
  (testing "nil body"
    (is (nil? (r/parse-http-resp (make-resp 304 nil nil))))
    (is (thrown-with-msg?
         RuntimeException #"Non-200 status code"
         (r/parse-http-resp (make-resp 404 nil nil)))))
  (testing "failing close"
    (let [body (proxy [ByteArrayInputStream] [(byte-array 0)]
                 (close []
                   (throw (new IOException "close failed"))))]
      (is (thrown-with-msg?
           RuntimeException #"Non-200 status code"
           (r/parse-http-resp (make-resp 500 nil body)))))))
